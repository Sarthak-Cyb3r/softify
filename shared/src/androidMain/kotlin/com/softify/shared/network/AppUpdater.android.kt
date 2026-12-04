package com.softify.shared.network

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.softify.shared.db.AndroidDatabaseContext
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
import java.io.File
import java.io.FileOutputStream

private class AndroidAppUpdater(
    private val client: HttpClient = createSoftifyHttpClient(),
) : AppUpdater {

    private val _status = MutableStateFlow(UpdateProgress.IDLE)
    override val status: StateFlow<UpdateProgress> = _status.asStateFlow()

    override suspend fun downloadAndInstall(
        release: ReleaseInfo,
        onProgress: (Float) -> Unit,
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val context = checkNotNull(AndroidDatabaseContext.appContext) {
                "AndroidDatabaseContext.appContext must be initialized before updating"
            }.applicationContext

            val downloadUrl = resolveApkAssetUrl(release)
            val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
            val apkFile = File(updatesDir, "softify-update.apk")
            val partFile = File(updatesDir, "softify-update.apk.part")
            if (partFile.exists()) partFile.delete()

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

                FileOutputStream(partFile).use { out ->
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

            if (apkFile.exists()) apkFile.delete()
            if (!partFile.renameTo(apkFile)) {
                partFile.copyTo(apkFile, overwrite = true)
                partFile.delete()
            }

            onProgress(1f)
            _status.value = UpdateProgress.READY

            _status.value = UpdateProgress.INSTALLING
            launchPackageInstaller(context, apkFile)

            _status.value = UpdateProgress.IDLE
            Result.success("Downloaded ${release.tag} and launched package installer")
        } catch (e: CancellationException) {
            _status.value = UpdateProgress.IDLE
            throw e
        } catch (t: Throwable) {
            _status.value = UpdateProgress.ERROR
            Result.failure(t)
        }
    }

    private fun resolveApkAssetUrl(release: ReleaseInfo): String {
        val candidate = release.downloadUrl?.trim().orEmpty()
        if (candidate.isNotEmpty() && candidate.endsWith(".apk", ignoreCase = true)) {
            return candidate
        }
        val base = candidate
            .takeIf { "/releases/download/" in it }
            ?.substringBeforeLast('/')
            ?: "https://github.com/Sarthak-Cyb3r/softify/releases/download/${release.tag}"
        val version = release.tag.removePrefix("v")
        return "$base/softify-$version.apk"
    }

    private fun launchPackageInstaller(context: Context, apkFile: File) {
        val apkUri: Uri = runCatching {
            val clazz = Class.forName("androidx.core.content.FileProvider")
            val method = clazz.getMethod(
                "getUriForFile",
                Context::class.java,
                String::class.java,
                File::class.java,
            )
            method.invoke(null, context, "${context.packageName}.fileprovider", apkFile) as Uri
        }.getOrElse {
            Uri.fromFile(apkFile)
        }

        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(apkUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(intent)
    }
}

actual fun createAppUpdater(): AppUpdater = AndroidAppUpdater()
