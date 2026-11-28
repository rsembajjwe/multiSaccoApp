package com.methaltech.sacco_staff_app

import android.content.Intent
import android.os.Build
import androidx.core.content.FileProvider
import io.flutter.embedding.android.FlutterFragmentActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodChannel
import java.io.File

// local_auth (biometric app lock) requires a FragmentActivity host,
// so this extends FlutterFragmentActivity rather than FlutterActivity.
class MainActivity : FlutterFragmentActivity() {
    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)
        MethodChannel(
            flutterEngine.dartExecutor.binaryMessenger,
            "com.methaltech.sacco_staff_app/app_info",
        ).setMethodCallHandler { call, result ->
            if (call.method != "getBuildNumber") {
                result.notImplemented()
                return@setMethodCallHandler
            }
            val packageInfo = packageManager.getPackageInfo(packageName, 0)
            val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                packageInfo.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                packageInfo.versionCode.toLong()
            }
            result.success(versionCode)
        }
        MethodChannel(
            flutterEngine.dartExecutor.binaryMessenger,
            "com.methaltech.sacco_staff_app/report_files",
        ).setMethodCallHandler { call, result ->
            if (call.method != "saveAndShare") {
                result.notImplemented()
                return@setMethodCallHandler
            }
            val bytes = call.argument<ByteArray>("bytes")
            val requestedName = call.argument<String>("fileName")
            val mimeType = call.argument<String>("mimeType") ?: "application/octet-stream"
            val title = call.argument<String>("title") ?: "Share report"
            if (bytes == null || requestedName.isNullOrBlank()) {
                result.error("INVALID_REPORT_FILE", "Report bytes and file name are required.", null)
                return@setMethodCallHandler
            }
            try {
                val safeName = requestedName.replace(Regex("[^A-Za-z0-9._-]"), "-")
                val reportDirectory = File(cacheDir, "shared_reports").apply { mkdirs() }
                val reportFile = File(reportDirectory, safeName).apply { writeBytes(bytes) }
                val uri = FileProvider.getUriForFile(
                    this,
                    "$packageName.fileprovider",
                    reportFile,
                )
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = mimeType
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                startActivity(Intent.createChooser(shareIntent, title))
                result.success(reportFile.absolutePath)
            } catch (exception: Exception) {
                result.error("REPORT_SHARE_FAILED", exception.message, null)
            }
        }
    }
}
