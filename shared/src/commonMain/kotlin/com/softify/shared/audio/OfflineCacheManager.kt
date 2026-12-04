package com.softify.shared.audio

import com.softify.shared.domain.Track
import io.ktor.client.HttpClient
import kotlinx.coroutines.flow.StateFlow

enum class DownloadStatus {
    QUEUED,
    DOWNLOADING,
    COMPLETED,
    FAILED,
    CANCELLED,
}

data class DownloadProgress(
    val trackId: String,
    val title: String,
    val progress: Float = 0f,
    val bytesDownloaded: Long = 0L,
    val totalBytes: Long = -1L,
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val errorMessage: String? = null,
)

data class CacheState(
    val playerCacheBytes: Long = 0L,
    val downloadCacheBytes: Long = 0L,
    val cacheLimitMb: Int = 512,
    val activeDownloads: Map<String, DownloadProgress> = emptyMap(),
    val downloadedTrackIds: Set<String> = emptySet(),
)

interface OfflineCacheManager {
    val state: StateFlow<CacheState>

    fun enqueueDownload(track: Track, streamUrl: String)
    fun removeDownload(trackId: String)
    fun cancelDownload(trackId: String)
    fun evictPlayerCache(maxBytes: Long)
    fun clearPlayerCache()
    fun resolveCachedUri(trackId: String): String?
    fun release()
}

expect fun createOfflineCacheManager(
    httpClient: HttpClient? = null,
    cacheLimitMb: Int = 512,
): OfflineCacheManager
