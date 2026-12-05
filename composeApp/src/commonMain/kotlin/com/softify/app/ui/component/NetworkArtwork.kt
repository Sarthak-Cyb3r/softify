package com.softify.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.softify.shared.network.fetchRemoteBytes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

expect fun decodePlatformImageBitmap(bytes: ByteArray): ImageBitmap?

private object ArtworkMemoryCache {
    private val cache = LinkedHashMap<String, ImageBitmap>(64, 0.75f)

    @Synchronized
    fun get(url: String): ImageBitmap? = cache[url]

    @Synchronized
    fun put(url: String, bmp: ImageBitmap) {
        if (cache.size >= 80) {
            val oldest = cache.entries.firstOrNull()?.key
            if (oldest != null) cache.remove(oldest)
        }
        cache[url] = bmp
    }

    suspend fun load(url: String): ImageBitmap? {
        get(url)?.let { return it }
        val decoded = withContext(Dispatchers.Default) {
            val bytes = fetchRemoteBytes(url) ?: return@withContext null
            decodePlatformImageBitmap(bytes)
        }
        if (decoded != null) {
            put(url, decoded)
        }
        return decoded
    }
}

@Composable
fun TrackArtwork(
    coverUrl: String?,
    title: String,
    modifier: Modifier = Modifier,
    size: Dp? = null,
    shape: Shape = MaterialTheme.shapes.small,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    iconTint: Color = MaterialTheme.colorScheme.primary,
    fallbackIconSize: Dp = 24.dp,
) {
    var bitmap by remember(coverUrl) {
        mutableStateOf(coverUrl?.let(ArtworkMemoryCache::get))
    }

    LaunchedEffect(coverUrl) {
        if (!coverUrl.isNullOrBlank() && ArtworkMemoryCache.get(coverUrl) == null) {
            bitmap = ArtworkMemoryCache.load(coverUrl)
        }
    }

    val sizedModifier = if (size != null) modifier.size(size) else modifier
    Box(
        contentAlignment = Alignment.Center,
        modifier = sizedModifier
            .clip(shape)
            .background(containerColor),
    ) {
        val loaded = bitmap
        if (loaded != null) {
            Image(
                bitmap = loaded,
                contentDescription = title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            FlaticonIcon(
                icon = SoftifyIcon.Music,
                contentDescription = title,
                size = fallbackIconSize,
                tint = iconTint,
            )
        }
    }
}
