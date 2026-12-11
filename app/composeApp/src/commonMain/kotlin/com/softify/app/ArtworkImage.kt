package com.softify.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Album
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.abs

expect fun decodeImageBitmap(bytes: ByteArray): ImageBitmap?

private object ArtworkCache {
    private val lock = Any()
    private val map = LinkedHashMap<String, ImageBitmap>(128, 0.75f, true)

    fun get(url: String): ImageBitmap? = synchronized(lock) { map[url] }

    fun put(url: String, bmp: ImageBitmap) {
        synchronized(lock) {
            if (map.size >= 120) {
                val eldest = map.entries.iterator().next().key
                map.remove(eldest)
            }
            map[url] = bmp
        }
    }
}

private suspend fun loadArtworkBitmap(url: String): ImageBitmap? {
    ArtworkCache.get(url)?.let { return it }
    return withContext(Dispatchers.IO) {
        runCatching {
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = 4500
            conn.readTimeout = 4500
            conn.setRequestProperty("User-Agent", "Softify/5.0.0")
            conn.instanceFollowRedirects = true
            conn.inputStream.use { stream ->
                val bytes = stream.readBytes()
                val bmp = decodeImageBitmap(bytes)
                if (bmp != null) {
                    ArtworkCache.put(url, bmp)
                }
                bmp
            }
        }.getOrNull()
    }
}

@Composable
fun ArtworkImage(
    url: String?,
    seed: String,
    size: Dp,
    cornerRadius: Dp = 12.dp,
    modifier: Modifier = Modifier,
) {
    var bitmap by remember(url) { mutableStateOf(url?.let { ArtworkCache.get(it) }) }
    LaunchedEffect(url) {
        if (!url.isNullOrBlank() && bitmap == null) {
            bitmap = loadArtworkBitmap(url)
        }
    }
    val shape = RoundedCornerShape(cornerRadius)
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(Color(0xFF1B202E)),
        contentAlignment = Alignment.Center,
    ) {
        val loaded = bitmap
        if (loaded != null) {
            Image(
                bitmap = loaded,
                contentDescription = seed,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            ProceduralArtworkFallback(seed = seed, iconSize = size * 0.42f)
        }
    }
}

@Composable
fun ArtworkBackdrop(
    url: String?,
    seed: String,
    reduceEffects: Boolean,
    modifier: Modifier = Modifier,
) {
    var bitmap by remember(url) { mutableStateOf(url?.let { ArtworkCache.get(it) }) }
    LaunchedEffect(url) {
        if (!url.isNullOrBlank() && bitmap == null) {
            bitmap = loadArtworkBitmap(url)
        }
    }
    Box(modifier = modifier.background(Color(0xFF0B0D12))) {
        val loaded = bitmap
        if (!reduceEffects && loaded != null) {
            Image(
                bitmap = loaded,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .blur(56.dp)
                    .alpha(0.36f),
            )
        } else {
            val h = abs(seed.hashCode())
            val c1 = Color.hsv((h % 360).toFloat(), 0.55f, 0.24f)
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawRect(
                    Brush.radialGradient(
                        colors = listOf(c1.copy(alpha = 0.5f), Color(0xFF0B0D12)),
                        center = Offset(this.size.width * 0.5f, this.size.height * 0.28f),
                        radius = this.size.maxDimension * 0.85f,
                    ),
                )
            }
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color(0x660B0D12),
                            Color(0xCC0B0D12),
                            Color(0xFF0B0D12),
                        ),
                    ),
                ),
        )
    }
}

@Composable
private fun ProceduralArtworkFallback(seed: String, iconSize: Dp) {
    val h = abs(seed.hashCode())
    val c1 = Color.hsv((h % 360).toFloat(), 0.48f, 0.36f)
    val c2 = Color.hsv(((h / 7 + 42) % 360).toFloat(), 0.42f, 0.18f)
    Canvas(modifier = Modifier.fillMaxSize()) {
        drawRect(Brush.linearGradient(listOf(c1, c2)))
    }
    Icon(
        imageVector = Icons.Filled.Album,
        contentDescription = null,
        tint = Color(0x99F4F6FA),
        modifier = Modifier.size(iconSize),
    )
}
