// SPDX-License-Identifier: MIT
//
// AppUpdater: native Android support for the Anivio-style in-app updater.
// Deliberately separate from liquid-glass-refraction so the glass module stays
// dependency-free.
//
// Capabilities:
// - Device ABI list (for choosing the best matching APK release asset)
// - Persisted updater preferences (channel, ignored release tag) via SharedPreferences
// - Unknown-sources permission check + settings launcher
// - Streamed SHA-256 verification (accepts file:// URI or plain path)
// - FileProvider content:// APK installer intent (in-place upgrade)

package expo.modules.appupdater

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import expo.modules.kotlin.modules.Module
import expo.modules.kotlin.modules.ModuleDefinition
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

class AppUpdaterModule : Module() {
  private val context: Context
    get() = appContext.reactContext
      ?: throw IllegalStateException("React context not available")

  private fun prefs() =
    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

  // Converts a file:// URI (from Expo FileSystem.documentDirectory / cacheDirectory)
  // or a plain filesystem path into a java.io.File.
  private fun resolveLocalFile(path: String): File {
    val cleanPath = if (path.startsWith("file://")) {
      Uri.parse(path).path ?: path.removePrefix("file://")
    } else {
      path
    }
    return File(cleanPath)
  }

  override fun definition() = ModuleDefinition {
    Name("AppUpdater")

    Function("getSupportedAbis") {
      Build.SUPPORTED_ABIS?.toList().orEmpty()
    }

    Function("getIgnoredTag") {
      prefs().getString(KEY_IGNORED_TAG, null)
    }

    Function("setIgnoredTag") { tag: String? ->
      val editor = prefs().edit()
      if (tag.isNullOrBlank()) editor.remove(KEY_IGNORED_TAG) else editor.putString(KEY_IGNORED_TAG, tag)
      editor.apply()
    }

    Function("getUpdateChannel") {
      prefs().getString(KEY_UPDATE_CHANNEL, null)
    }

    Function("setUpdateChannel") { channel: String ->
      prefs().edit().putString(KEY_UPDATE_CHANNEL, channel).apply()
    }

    Function("canInstall") {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        try {
          context.packageManager.canRequestPackageInstalls()
        } catch (_: SecurityException) {
          true
        }
      } else {
        true
      }
    }

    Function("openUnknownSourcesSettings") {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
          data = Uri.parse("package:${context.packageName}")
          addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
      }
    }

    Function("installApk") { path: String ->
      val file = resolveLocalFile(path)
      if (!file.exists()) {
        throw IllegalArgumentException("Update APK not found at ${file.absolutePath}")
      }
      val uri = FileProvider.getUriForFile(
        context,
        "${context.packageName}.appupdater.fileprovider",
        file,
      )
      val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, "application/vnd.android.package-archive")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      }
      if (intent.resolveActivity(context.packageManager) == null) {
        throw IllegalStateException("No activity can install this APK")
      }
      context.startActivity(intent)
    }

    AsyncFunction("sha256File") { path: String ->
      val file = resolveLocalFile(path)
      val digest = MessageDigest.getInstance("SHA-256")
      FileInputStream(file).use { input ->
        val buffer = ByteArray(8192)
        var read: Int
        while (input.read(buffer).also { read = it } != -1) {
          digest.update(buffer, 0, read)
        }
      }
      digest.digest().joinToString("") { "%02x".format(it) }
    }
  }

  companion object {
    private const val PREFS_NAME = "liquid_haz_updater"
    private const val KEY_IGNORED_TAG = "ignored_release_tag"
    private const val KEY_UPDATE_CHANNEL = "update_channel"
  }
}
