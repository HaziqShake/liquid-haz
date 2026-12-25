package com.liquidhaz.kotlin

import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class KotlinUpdateInfo(
    val buildNumber: Int,
    val tagName: String,
    val apkUrl: String,
    val sha256Url: String?,
    val notes: String,
)

object AppUpdater {
    private const val REPO = "HaziqShake/liquid-haz"
    private const val TAG_PREFIX = "kotlin-build-"
    private const val APK_NAME = "liquid-haz-kotlin.apk"

    suspend fun checkForUpdate(currentBuild: Int): KotlinUpdateInfo? = withContext(Dispatchers.IO) {
        val url = URL("https://api.github.com/repos/$REPO/releases?per_page=20")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            setRequestProperty("Accept", "application/vnd.github+json")
            connectTimeout = 10_000
            readTimeout = 10_000
        }
        try {
            if (conn.responseCode !in 200..299) return@withContext null
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val releases = JSONArray(body)
            var best: KotlinUpdateInfo? = null
            for (i in 0 until releases.length()) {
                val rel = releases.getJSONObject(i)
                if (rel.optBoolean("draft", false)) continue
                val tag = rel.optString("tag_name", "")
                if (!tag.startsWith(TAG_PREFIX)) continue
                val build = tag.removePrefix(TAG_PREFIX).toIntOrNull() ?: continue
                if (build <= currentBuild) continue
                val assets = rel.optJSONArray("assets") ?: continue
                var apkUrl: String? = null
                var shaUrl: String? = null
                for (j in 0 until assets.length()) {
                    val asset = assets.getJSONObject(j)
                    val name = asset.optString("name", "")
                    val dl = asset.optString("browser_download_url", "")
                    if (name == APK_NAME) apkUrl = dl
                    else if (name == "$APK_NAME.sha256") shaUrl = dl
                }
                if (apkUrl != null && (best == null || build > best.buildNumber)) {
                    best = KotlinUpdateInfo(
                        buildNumber = build,
                        tagName = tag,
                        apkUrl = apkUrl,
                        sha256Url = shaUrl,
                        notes = rel.optString("body", "").trim(),
                    )
                }
            }
            best
        } finally {
            conn.disconnect()
        }
    }

    suspend fun downloadAndVerify(
        context: Context,
        info: KotlinUpdateInfo,
        onProgress: (Float) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val apkFile = File(dir, APK_NAME)
        val conn = (URL(info.apkUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
        }
        val digest = MessageDigest.getInstance("SHA-256")
        try {
            val total = conn.contentLengthLong.coerceAtLeast(1L)
            var downloaded = 0L
            conn.inputStream.use { input ->
                apkFile.outputStream().use { output ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        output.write(buf, 0, n)
                        digest.update(buf, 0, n)
                        downloaded += n
                        onProgress((downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f))
                    }
                }
            }
        } finally {
            conn.disconnect()
        }

        if (info.sha256Url != null) {
            val expected = fetchExpectedSha256(info.sha256Url)
            if (expected != null) {
                val actual = digest.digest().joinToString("") { "%02x".format(it) }
                if (!actual.equals(expected, ignoreCase = true)) {
                    apkFile.delete()
                    error("SHA-256 mismatch: expected $expected, got $actual")
                }
            }
        }
        apkFile
    }

    private fun fetchExpectedSha256(urlString: String): String? {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 10_000
        }
        return try {
            if (conn.responseCode !in 200..299) return null
            val text = conn.inputStream.bufferedReader().use { it.readText() }.trim()
            text.split(Regex("\\s+")).firstOrNull()?.takeIf { it.length == 64 }
        } catch (_: Throwable) {
            null
        } finally {
            conn.disconnect()
        }
    }

    fun canInstallPackages(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun openInstallPermissionSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                data = android.net.Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }

    fun installApk(context: Context, apkFile: File) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile,
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}
