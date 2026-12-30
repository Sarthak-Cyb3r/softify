package com.softify.data.resolvers

import com.softify.core.model.StreamInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * Desktop `yt-dlp` resolver preferring AAC-LC M4A (`itag 140`) and detecting WebM/Opus accurately.
 */
class YtDlpDesktopResolver {
    suspend fun resolve(videoId: String): StreamInfo? = withContext(Dispatchers.IO) {
        runCatching {
            val proc = ProcessBuilder(
                "yt-dlp",
                "--no-warnings",
                "-g",
                "-f",
                "bestaudio[ext=m4a]/bestaudio",
                "https://www.youtube.com/watch?v=$videoId",
            ).start()
            val finished = proc.waitFor(10, TimeUnit.SECONDS)
            if (!finished) {
                proc.destroyForcibly()
                return@withContext null
            }
            if (proc.exitValue() != 0) return@withContext null
            val url = proc.inputStream.bufferedReader().readLines()
                .firstOrNull { it.startsWith("http") }?.trim() ?: return@withContext null
            val isWebm = url.contains("mime=audio%2Fwebm") || url.contains(".webm")
            StreamInfo(
                url = url,
                container = if (isWebm) "webm" else "m4a",
                codec = if (isWebm) "opus" else "aac",
                bitrateBps = if (isWebm) 160_000 else 129_000,
                providerName = "yt_dlp (desktop)",
                headers = mapOf(
                    "User-Agent" to "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 Chrome/148.0.0.0 Safari/537.36",
                ),
            )
        }.getOrNull()
    }
}
