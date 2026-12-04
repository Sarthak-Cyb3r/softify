package com.softify.shared.audio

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
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.FileTime
import java.util.concurrent.ConcurrentHashMap
import kotlin.io.path.deleteIfExists
import kotlin.io.path.exists
import kotlin.io.path.fileSize
import kotlin.io.path.getLastModifiedTime
import kotlin.io.path.isRegularFile
import kotlin.io.path.name
import kotlin.io.path.outputStream
import kotlin.io.path.setLastModifiedTime

class DesktopOfflineCacheManager(
    httpClient: HttpClient? = null,
    private val cacheLimitMb: Int = 512,
    playerCacheDirOverride: Path? = null,
    downloadDirOverride: Path? = null,
) : OfflineCacheManager {

    private val client: HttpClient = httpClient ?: createSoftifyHttpClient()
    private val ownsClient: Boolean = httpClient == null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val playerCacheDir: Path = (playerCacheDirOverride ?: defaultPlayerCacheDir()).also {
        Files.createDirectories(it)
    }
    private val downloadDir: Path = (downloadDirOverride ?: defaultDownloadDir()).also {
        Files.createDirectories(it)
    }

    private val activeJobs = ConcurrentHashMap<String, Job>()
    private val _state = MutableStateFlow(CacheState(cacheLimitMb = cacheLimitMb))
    override val state: StateFlow<CacheState> = _state.asStateFlow()

    init {
        evictPlayerCacheInternal(cacheLimitMb.coerceAtLeast(16) * 1024L * 1024L)
        refreshStats()
    }

    override fun enqueueDownload(track: Track, streamUrl: String) {
        if (streamUrl.isBlank()) return
        val finalPath = downloadPath(track.id)
        if (finalPath.exists() && runCatching { finalPath.fileSize() > 0L }.getOrDefault(false)) {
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
            val partPath = downloadDir.resolve("${sanitizeTrackId(track.id)}.part")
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

                    partPath.outputStream().use { out ->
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

                runCatching {
                    Files.move(
                        partPath,
                        finalPath,
                        StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE,
                    )
                }.recoverCatching {
                    Files.move(partPath, finalPath, StandardCopyOption.REPLACE_EXISTING)
                }.getOrThrow()

                _state.update { current ->
                    current.copy(activeDownloads = current.activeDownloads - track.id)
                }
                refreshStats()
            } catch (_: CancellationException) {
                runCatching { partPath.deleteIfExists() }
                _state.update { current ->
                    current.copy(activeDownloads = current.activeDownloads - track.id)
                }
                refreshStats()
            } catch (t: Throwable) {
                runCatching { partPath.deleteIfExists() }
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
        runCatching { downloadDir.resolve("${sanitizeTrackId(trackId)}.part").deleteIfExists() }
        _state.update { current ->
            current.copy(activeDownloads = current.activeDownloads - trackId)
        }
    }

    override fun removeDownload(trackId: String) {
        cancelDownload(trackId)
        runCatching { downloadPath(trackId).deleteIfExists() }
        refreshStats()
    }

    override fun evictPlayerCache(maxBytes: Long) {
        scope.launch {
            evictPlayerCacheInternal(maxBytes)
            refreshStats()
        }
    }

    override fun clearPlayerCache() {
        evictPlayerCache(0L)
    }

    override fun resolveCachedUri(trackId: String): String? {
        val downloaded = downloadPath(trackId)
        if (downloaded.exists() && runCatching { downloaded.fileSize() > 0L }.getOrDefault(false)) {
            return downloaded.toUri().toString()
        }
        val cached = playerCachePath(trackId)
        if (cached.exists() && runCatching { cached.fileSize() > 0L }.getOrDefault(false)) {
            runCatching { cached.setLastModifiedTime(FileTime.fromMillis(System.currentTimeMillis())) }
            return cached.toUri().toString()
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

    private fun evictPlayerCacheInternal(maxBytes: Long) {
        val targetBytes = maxBytes.coerceAtLeast(0L)
        if (!playerCacheDir.exists()) return
        val entries = Files.list(playerCacheDir).use { stream ->
            stream.filter { it.isRegularFile() }
                .map { path ->
                    val size = runCatching { path.fileSize() }.getOrDefault(0L)
                    val mtime = runCatching { path.getLastModifiedTime().toMillis() }.getOrDefault(0L)
                    Triple(path, size, mtime)
                }
                .toList()
        }

        if (targetBytes == 0L) {
            entries.forEach { (path, _, _) -> runCatching { path.deleteIfExists() } }
            return
        }

        var totalSize = entries.sumOf { it.second }
        if (totalSize <= targetBytes) return

        val oldestFirst = entries.sortedBy { it.third }
        for ((path, size, _) in oldestFirst) {
            if (totalSize <= targetBytes) break
            if (runCatching { path.deleteIfExists() }.getOrDefault(false)) {
                totalSize = (totalSize - size).coerceAtLeast(0L)
            }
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
        val playerBytes = directoryBytes(playerCacheDir)
        val downloadBytes = directoryBytes(downloadDir)
        val downloadedIds = if (downloadDir.exists()) {
            Files.list(downloadDir).use { stream ->
                stream.filter {
                    it.isRegularFile() &&
                        it.name.endsWith(AUDIO_EXT) &&
                        runCatching { it.fileSize() > 0L }.getOrDefault(false)
                }
                    .map { it.name.removeSuffix(AUDIO_EXT) }
                    .toList()
                    .toSet()
            }
        } else {
            emptySet()
        }

        _state.update { current ->
            current.copy(
                playerCacheBytes = playerBytes,
                downloadCacheBytes = downloadBytes,
                downloadedTrackIds = downloadedIds,
            )
        }
    }

    private fun directoryBytes(dir: Path): Long {
        if (!dir.exists()) return 0L
        return Files.list(dir).use { stream ->
            stream.filter { it.isRegularFile() }
                .mapToLong { runCatching { it.fileSize() }.getOrDefault(0L) }
                .sum()
        }
    }

    private fun downloadPath(trackId: String): Path =
        downloadDir.resolve("${sanitizeTrackId(trackId)}$AUDIO_EXT")

    private fun playerCachePath(trackId: String): Path =
        playerCacheDir.resolve("${sanitizeTrackId(trackId)}$AUDIO_EXT")

    private fun sanitizeTrackId(trackId: String): String =
        trackId.replace(Regex("[^A-Za-z0-9._-]"), "_")

    companion object {
        private const val AUDIO_EXT = ".audio"
        private const val DEFAULT_BUFFER_SIZE = 16 * 1024
        private const val PROGRESS_STEP_BYTES = 32 * 1024L

        private fun defaultPlayerCacheDir(): Path {
            val base = System.getenv("XDG_CACHE_HOME")
                ?.takeIf { it.isNotBlank() }
                ?.let { Path.of(it) }
                ?: Path.of(System.getProperty("user.home"), ".cache")
            return base.resolve("softify").resolve("player_cache")
        }

        private fun defaultDownloadDir(): Path {
            val base = System.getenv("XDG_DATA_HOME")
                ?.takeIf { it.isNotBlank() }
                ?.let { Path.of(it) }
                ?: Path.of(System.getProperty("user.home"), ".local", "share")
            return base.resolve("softify").resolve("downloads")
        }
    }
}

actual fun createOfflineCacheManager(
    httpClient: HttpClient?,
    cacheLimitMb: Int,
): OfflineCacheManager = DesktopOfflineCacheManager(
    httpClient = httpClient,
    cacheLimitMb = cacheLimitMb,
)
