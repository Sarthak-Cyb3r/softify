package com.softify.shared.audio

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import com.softify.shared.db.AndroidDatabaseContext
import com.softify.shared.domain.Track
import com.softify.shared.network.createSoftifyHttpClient
import io.ktor.client.HttpClient
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.contentLength
import io.ktor.http.isSuccess
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap

@OptIn(UnstableApi::class)
object AndroidCacheHolder {
    @Volatile
    private var playerCache: SimpleCache? = null

    @Volatile
    private var downloadCache: SimpleCache? = null

    @Volatile
    private var databaseProvider: StandaloneDatabaseProvider? = null

    private fun getDatabaseProvider(context: Context): StandaloneDatabaseProvider {
        databaseProvider?.let { return it }
        return synchronized(this) {
            databaseProvider ?: StandaloneDatabaseProvider(context.applicationContext)
                .also { databaseProvider = it }
        }
    }

    fun getPlayerCache(context: Context, cacheLimitMb: Int): SimpleCache {
        playerCache?.let { return it }
        return synchronized(this) {
            playerCache ?: run {
                val dir = File(context.applicationContext.cacheDir, "exoplayer").apply { mkdirs() }
                val maxBytes = cacheLimitMb.coerceAtLeast(16) * 1024L * 1024L
                SimpleCache(
                    dir,
                    LeastRecentlyUsedCacheEvictor(maxBytes),
                    getDatabaseProvider(context),
                ).also { playerCache = it }
            }
        }
    }

    fun getDownloadCache(context: Context): SimpleCache {
        downloadCache?.let { return it }
        return synchronized(this) {
            downloadCache ?: run {
                val dir = File(context.applicationContext.filesDir, "download").apply { mkdirs() }
                SimpleCache(
                    dir,
                    NoOpCacheEvictor(),
                    getDatabaseProvider(context),
                ).also { downloadCache = it }
            }
        }
    }

    fun release() {
        synchronized(this) {
            runCatching { playerCache?.release() }
            runCatching { downloadCache?.release() }
            playerCache = null
            downloadCache = null
        }
    }
}

@OptIn(UnstableApi::class)
class AndroidOfflineCacheManager(
    private val context: Context,
    httpClient: HttpClient? = null,
    private val cacheLimitMb: Int = 512,
) : OfflineCacheManager {

    private val client: HttpClient = httpClient ?: createSoftifyHttpClient()
    private val ownsClient: Boolean = httpClient == null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val playerCacheDir = File(context.applicationContext.cacheDir, "exoplayer").apply { mkdirs() }
    private val downloadDir = File(context.applicationContext.filesDir, "download").apply { mkdirs() }
    private val tracksDir = File(downloadDir, "tracks").apply { mkdirs() }

    private val playerCache: SimpleCache = AndroidCacheHolder.getPlayerCache(context, cacheLimitMb)
    private val downloadCache: SimpleCache = AndroidCacheHolder.getDownloadCache(context)

    private val activeJobs = ConcurrentHashMap<String, Job>()
    private val _state = MutableStateFlow(CacheState(cacheLimitMb = cacheLimitMb))
    override val state: StateFlow<CacheState> = _state.asStateFlow()

    init {
        refreshStats()
    }

    override fun enqueueDownload(track: Track, streamUrl: String) {
        if (streamUrl.isBlank()) return
        val existingFile = trackFile(track.id)
        if (existingFile.exists() && existingFile.length() > 0L) {
            refreshStats()
            return
        }
        if (activeJobs[track.id]?.isActive == true) return

        _state.update { current ->
            current.copy(
                activeDownloads = current.activeDownloads + (
                    track.id to DownloadProgress(
                        trackId = track.id,
                        title = track.title,
                        progress = 0f,
                        bytesDownloaded = 0L,
                        totalBytes = -1L,
                        status = DownloadStatus.QUEUED,
                    )
                ),
            )
        }

        val job = scope.launch {
            val partFile = File(tracksDir, "${sanitizeTrackId(track.id)}.part")
            val finalFile = trackFile(track.id)
            try {
                updateDownloadProgress(
                    trackId = track.id,
                    title = track.title,
                    progress = 0f,
                    bytesDownloaded = 0L,
                    totalBytes = -1L,
                    status = DownloadStatus.DOWNLOADING,
                )

                client.prepareGet(streamUrl).execute { response ->
                    if (!response.status.isSuccess()) {
                        error("HTTP ${response.status.value} while downloading ${track.title}")
                    }
                    val totalBytes = response.contentLength() ?: -1L
                    val channel = response.bodyAsChannel()
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    var downloaded = 0L
                    var lastReportedBytes = 0L

                    FileOutputStream(partFile).use { out ->
                        while (!channel.isClosedForRead) {
                            val read = channel.readAvailable(buffer)
                            if (read <= 0) break
                            out.write(buffer, 0, read)
                            downloaded += read
                            if (downloaded - lastReportedBytes >= PROGRESS_STEP_BYTES) {
                                lastReportedBytes = downloaded
                                val pct = if (totalBytes > 0L) {
                                    (downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                                } else {
                                    0f
                                }
                                updateDownloadProgress(
                                    trackId = track.id,
                                    title = track.title,
                                    progress = pct,
                                    bytesDownloaded = downloaded,
                                    totalBytes = totalBytes,
                                    status = DownloadStatus.DOWNLOADING,
                                )
                            }
                        }
                        out.flush()
                    }
                }

                if (finalFile.exists()) finalFile.delete()
                if (!partFile.renameTo(finalFile)) {
                    partFile.copyTo(finalFile, overwrite = true)
                    partFile.delete()
                }

                _state.update { current ->
                    current.copy(
                        activeDownloads = current.activeDownloads - track.id,
                    )
                }
                refreshStats()
            } catch (_: CancellationException) {
                partFile.delete()
                _state.update { current ->
                    current.copy(activeDownloads = current.activeDownloads - track.id)
                }
                refreshStats()
            } catch (t: Throwable) {
                partFile.delete()
                _state.update { current ->
                    current.copy(
                        activeDownloads = current.activeDownloads + (
                            track.id to DownloadProgress(
                                trackId = track.id,
                                title = track.title,
                                progress = 0f,
                                bytesDownloaded = 0L,
                                totalBytes = -1L,
                                status = DownloadStatus.FAILED,
                                errorMessage = t.message ?: "Download failed",
                            )
                        ),
                    )
                }
            } finally {
                activeJobs.remove(track.id)
            }
        }
        activeJobs[track.id] = job
    }

    override fun cancelDownload(trackId: String) {
        activeJobs.remove(trackId)?.cancel()
        File(tracksDir, "${sanitizeTrackId(trackId)}.part").delete()
        _state.update { current ->
            current.copy(activeDownloads = current.activeDownloads - trackId)
        }
    }

    override fun removeDownload(trackId: String) {
        cancelDownload(trackId)
        trackFile(trackId).delete()
        runCatching { downloadCache.removeResource(trackId) }
        refreshStats()
    }

    override fun evictPlayerCache(maxBytes: Long) {
        val targetBytes = maxBytes.coerceAtLeast(0L)
        scope.launch {
            runCatching {
                if (targetBytes == 0L) {
                    playerCache.keys.toList().forEach { key ->
                        playerCache.removeResource(key)
                    }
                } else {
                    val keys = playerCache.keys.toList()
                    var currentSize = playerCache.cacheSpace
                    for (key in keys) {
                        if (currentSize <= targetBytes) break
                        val spans = playerCache.getCachedSpans(key)
                        val keyBytes = spans.sumOf { it.length.coerceAtLeast(0L) }
                        playerCache.removeResource(key)
                        currentSize = (currentSize - keyBytes).coerceAtLeast(0L)
                    }
                }
            }
            refreshStats()
        }
    }

    override fun clearPlayerCache() {
        evictPlayerCache(0L)
    }

    override fun resolveCachedUri(trackId: String): String? {
        val downloaded = trackFile(trackId)
        if (downloaded.exists() && downloaded.length() > 0L) {
            return downloaded.toURI().toString()
        }
        val playerFile = File(playerCacheDir, "${sanitizeTrackId(trackId)}.audio")
        if (playerFile.exists() && playerFile.length() > 0L) {
            playerFile.setLastModified(System.currentTimeMillis())
            return playerFile.toURI().toString()
        }
        return null
    }

    override fun release() {
        activeJobs.values.forEach { it.cancel() }
        activeJobs.clear()
        scope.cancel()
        if (ownsClient) {
            runCatching { client.close() }
        }
    }

    private fun updateDownloadProgress(
        trackId: String,
        title: String,
        progress: Float,
        bytesDownloaded: Long,
        totalBytes: Long,
        status: DownloadStatus,
    ) {
        _state.update { current ->
            current.copy(
                activeDownloads = current.activeDownloads + (
                    trackId to DownloadProgress(
                        trackId = trackId,
                        title = title,
                        progress = progress,
                        bytesDownloaded = bytesDownloaded,
                        totalBytes = totalBytes,
                        status = status,
                    )
                ),
            )
        }
    }

    private fun refreshStats() {
        val downloadedIds = tracksDir.listFiles()
            ?.asSequence()
            ?.filter { it.isFile && it.name.endsWith(AUDIO_EXT) && it.length() > 0L }
            ?.map { it.name.removeSuffix(AUDIO_EXT) }
            ?.toSet()
            ?: emptySet()

        val downloadBytes = (tracksDir.listFiles()?.sumOf { if (it.isFile) it.length() else 0L } ?: 0L) +
            runCatching { downloadCache.cacheSpace }.getOrDefault(0L)
        val playerBytes = runCatching { playerCache.cacheSpace }.getOrDefault(0L)

        _state.update { current ->
            current.copy(
                playerCacheBytes = playerBytes,
                downloadCacheBytes = downloadBytes,
                downloadedTrackIds = downloadedIds,
            )
        }
    }

    private fun trackFile(trackId: String): File =
        File(tracksDir, "${sanitizeTrackId(trackId)}$AUDIO_EXT")

    private fun sanitizeTrackId(trackId: String): String =
        trackId.replace(Regex("[^A-Za-z0-9._-]"), "_")

    companion object {
        private const val AUDIO_EXT = ".audio"
        private const val DEFAULT_BUFFER_SIZE = 16 * 1024
        private const val PROGRESS_STEP_BYTES = 32 * 1024L
    }
}

actual fun createOfflineCacheManager(
    httpClient: HttpClient?,
    cacheLimitMb: Int,
): OfflineCacheManager {
    val ctx = checkNotNull(AndroidDatabaseContext.appContext) {
        "AndroidDatabaseContext.appContext must be initialized before creating OfflineCacheManager"
    }
    return AndroidOfflineCacheManager(
        context = ctx,
        httpClient = httpClient,
        cacheLimitMb = cacheLimitMb,
    )
}
