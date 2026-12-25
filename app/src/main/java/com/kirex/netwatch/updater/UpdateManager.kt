package com.kirex.netwatch.updater

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.kirex.netwatch.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class ReleaseUpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val apkDownloadUrl: String,
    val expectedSha256: String?,
    val releaseNotes: String,
    val releasePageUrl: String
)

object UpdateManager {
    private const val GITHUB_LATEST_RELEASE_URL =
        "https://api.github.com/repos/kire2025/kirex/releases/latest"

    /**
     * Checks GitHub Releases for a newer signed APK version.
     * Returns ReleaseUpdateInfo if an update with a higher versionCode is available, else null.
     */
    suspend fun checkForUpdate(): Result<ReleaseUpdateInfo?> = withContext(Dispatchers.IO) {
        runCatching {
            val releaseJson = httpGetText(GITHUB_LATEST_RELEASE_URL)
            val root = JSONObject(releaseJson)
            val assets = root.optJSONArray("assets") ?: return@runCatching null
            val releasePageUrl = root.optString("html_url", "https://github.com/kire2025/kirex/releases")
            val releaseNotes = root.optString("body", "")

            var versionJsonUrl: String? = null
            var apkAssetUrl: String? = null
            var apkAssetDigest: String? = null

            for (i in 0 until assets.length()) {
                val asset = assets.getJSONObject(i)
                val name = asset.optString("name", "")
                val downloadUrl = asset.optString("browser_download_url", "")
                if (name == "version.json" && downloadUrl.isNotBlank()) {
                    versionJsonUrl = downloadUrl
                } else if (name.endsWith(".apk") && downloadUrl.isNotBlank()) {
                    apkAssetUrl = downloadUrl
                    val digest = asset.optString("digest", "")
                    if (digest.startsWith("sha256:", ignoreCase = true)) {
                        apkAssetDigest = digest.substringAfter(":").lowercase()
                    }
                }
            }

            if (versionJsonUrl != null) {
                val manifest = JSONObject(httpGetText(versionJsonUrl))
                val remoteCode = manifest.optInt("versionCode", 0)
                val remoteName = manifest.optString("versionName", root.optString("tag_name", ""))
                val apkUrl = manifest.optString("apkUrl", "").ifBlank { apkAssetUrl ?: return@runCatching null }
                val sha256 = manifest.optString("sha256", "").lowercase().ifBlank { apkAssetDigest }
                val notes = manifest.optString("notes", "").ifBlank { releaseNotes }

                if (remoteCode > BuildConfig.VERSION_CODE) {
                    return@runCatching ReleaseUpdateInfo(
                        versionCode = remoteCode,
                        versionName = remoteName,
                        apkDownloadUrl = apkUrl,
                        expectedSha256 = sha256,
                        releaseNotes = notes,
                        releasePageUrl = releasePageUrl
                    )
                }
                return@runCatching null
            }

            // Fallback when version.json is absent: compare tag name against current versionName
            val tag = root.optString("tag_name", "").removePrefix("v")
            if (apkAssetUrl != null && tag.isNotBlank() && tag != BuildConfig.VERSION_NAME) {
                ReleaseUpdateInfo(
                    versionCode = BuildConfig.VERSION_CODE + 1,
                    versionName = tag,
                    apkDownloadUrl = apkAssetUrl,
                    expectedSha256 = apkAssetDigest,
                    releaseNotes = releaseNotes,
                    releasePageUrl = releasePageUrl
                )
            } else {
                null
            }
        }
    }

    /**
     * Downloads the signed APK into app cache and verifies its SHA-256 digest before returning.
     */
    suspend fun downloadAndVerifyApk(
        context: Context,
        update: ReleaseUpdateInfo,
        onProgress: (Float) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
            val targetFile = File(updatesDir, "kirex-netwatch-${update.versionName}.apk")
            if (targetFile.exists()) targetFile.delete()

            val conn = (URL(update.apkDownloadUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 15_000
                readTimeout = 30_000
                setRequestProperty("User-Agent", "KirexNetWatch/${BuildConfig.VERSION_NAME}")
            }

            try {
                val code = conn.responseCode
                if (code !in 200..299) {
                    throw IllegalStateException("Download failed with HTTP $code")
                }

                val totalBytes = conn.contentLengthLong
                val digest = MessageDigest.getInstance("SHA-256")
                var downloaded = 0L
                val buffer = ByteArray(16 * 1024)

                conn.inputStream.use { input ->
                    FileOutputStream(targetFile).use { output ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            digest.update(buffer, 0, read)
                            downloaded += read
                            if (totalBytes > 0) {
                                onProgress((downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f))
                            }
                        }
                    }
                }

                val actualSha256 = digest.digest().joinToString("") { "%02x".format(it) }
                val expected = update.expectedSha256?.lowercase()?.trim()
                if (!expected.isNullOrBlank() && actualSha256 != expected) {
                    targetFile.delete()
                    throw SecurityException("APK SHA-256 verification failed! Expected $expected, got $actualSha256")
                }

                onProgress(1f)
                targetFile
            } finally {
                conn.disconnect()
            }
        }
    }

    fun launchInstall(context: Context, apkFile: File) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(intent)
    }

    private fun httpGetText(urlString: String): String {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = true
            connectTimeout = 10_000
            readTimeout = 15_000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "KirexNetWatch/${BuildConfig.VERSION_NAME}")
        }
        return try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("GitHub API returned HTTP $code")
            }
            conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }
}
