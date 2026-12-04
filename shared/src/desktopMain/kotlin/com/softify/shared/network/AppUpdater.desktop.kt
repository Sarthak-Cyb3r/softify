package com.softify.shared.network

import com.softify.shared.domain.ReleaseInfo
import io.ktor.client.HttpClient
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.contentLength
import io.ktor.http.isSuccess
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import kotlin.io.path.deleteIfExists
import kotlin.io.path.outputStream

private class DesktopAppUpdater(
    private val client: HttpClient = createSoftifyHttpClient(),
) : AppUpdater {

    private val _status = MutableStateFlow(UpdateProgress.IDLE)
    override val status: StateFlow<UpdateProgress> = _status.asStateFlow()

    override suspend fun downloadAndInstall(
        release: ReleaseInfo,
        onProgress: (Float) -> Unit,
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val downloadUrl = resolveLinuxAssetUrl(release)
            val updatesDir = resolveUpdatesCacheDir().also { Files.createDirectories(it) }
            val installDir = resolveInstallDir().also { Files.createDirectories(it) }

            val fileName = downloadUrl.substringAfterLast('/').ifBlank { "softify-update.tar.gz" }
            val archivePath = updatesDir.resolve(fileName)
            val partPath = updatesDir.resolve("$fileName.part")
            partPath.deleteIfExists()

            _status.value = UpdateProgress.DOWNLOADING
            onProgress(0f)

            client.prepareGet(downloadUrl).execute { response ->
                if (!response.status.isSuccess()) {
                    error("HTTP ${response.status.value} while downloading $downloadUrl")
                }
                val totalBytes = response.contentLength() ?: -1L
                val channel = response.bodyAsChannel()
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                var downloaded = 0L

                partPath.outputStream().use { out ->
                    while (!channel.isClosedForRead) {
                        val read = channel.readAvailable(buffer)
                        if (read <= 0) break
                        out.write(buffer, 0, read)
                        downloaded += read
                        if (totalBytes > 0L) {
                            onProgress((downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f))
                        }
                    }
                    out.flush()
                }
            }

            Files.move(partPath, archivePath, StandardCopyOption.REPLACE_EXISTING)
            onProgress(1f)
            _status.value = UpdateProgress.READY

            _status.value = UpdateProgress.INSTALLING
            val process = ProcessBuilder(
                "tar",
                "-xzf",
                archivePath.toAbsolutePath().toString(),
                "-C",
                installDir.toAbsolutePath().toString(),
            ).redirectErrorStream(true).start()

            val tarOutput = process.inputStream.bufferedReader().readText().trim()
            val exitCode = process.waitFor()
            if (exitCode != 0) {
                error("tar extraction failed (exit $exitCode)${if (tarOutput.isNotEmpty()) ": $tarOutput" else ""}")
            }

            _status.value = UpdateProgress.IDLE
            Result.success("Updated to ${release.tag} in ${installDir.toAbsolutePath()}")
        } catch (e: CancellationException) {
            _status.value = UpdateProgress.IDLE
            throw e
        } catch (t: Throwable) {
            _status.value = UpdateProgress.ERROR
            Result.failure(t)
        }
    }

    private fun resolveLinuxAssetUrl(release: ReleaseInfo): String {
        val candidate = release.downloadUrl?.trim().orEmpty()
        if (candidate.isNotEmpty() &&
            (candidate.endsWith(".tar.gz", ignoreCase = true) || candidate.contains("linux", ignoreCase = true))
        ) {
            return candidate
        }
        val base = candidate
            .takeIf { "/releases/download/" in it }
            ?.substringBeforeLast('/')
            ?: "https://github.com/SarthakKumar08/softify/releases/download/${release.tag}"
        val version = release.tag.removePrefix("v")
        return "$base/softify-$version-linux-x86_64.tar.gz"
    }

    private fun resolveUpdatesCacheDir(): Path {
        val cacheBase = System.getenv("XDG_CACHE_HOME")
            ?.takeIf { it.isNotBlank() }
            ?.let { Path.of(it) }
            ?: Path.of(System.getProperty("user.home"), ".cache")
        return cacheBase.resolve("softify").resolve("updates")
    }

    private fun resolveInstallDir(): Path {
        val dataBase = System.getenv("XDG_DATA_HOME")
            ?.takeIf { it.isNotBlank() }
            ?.let { Path.of(it) }
            ?: Path.of(System.getProperty("user.home"), ".local", "share")
        return dataBase.resolve("softify")
    }
}

actual fun createAppUpdater(): AppUpdater = DesktopAppUpdater()
