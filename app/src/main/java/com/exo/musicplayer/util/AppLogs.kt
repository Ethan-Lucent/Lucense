package com.exo.musicplayer.util

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Process
import androidx.core.content.FileProvider
import com.exo.musicplayer.BuildConfig
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Captures recent process logcat output into a small text file under cache/logs/
 * and launches a share sheet so bug reports can attach it directly.
 */
object AppLogs {

    fun share(context: Context): Boolean = runCatching {
        val dir = File(context.cacheDir, "logs").apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val file = File(dir, "lucense-log-$stamp.txt")
        // Keep only the latest couple of snapshots so cache stays clean.
        dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(2)?.forEach { it.delete() }

        val header = buildString {
            appendLine("Lucense ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            appendLine("Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT}) · ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("Captured: $stamp")
            appendLine("------------------------------------------------------------")
        }
        val pid = Process.myPid().toString()
        val lines = runCatching {
            val proc = ProcessBuilder("logcat", "-d", "-v", "time", "--pid=$pid", "-t", "500")
                .redirectErrorStream(true)
                .start()
            val out = proc.inputStream.bufferedReader().use { it.readText() }
            proc.waitFor()
            out
        }.getOrDefault("(logcat unavailable on this device)\n")

        file.writeText(header + lines)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.shared", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            clipData = ClipData.newRawUri(file.name, uri)
            putExtra(Intent.EXTRA_SUBJECT, "Lucense ${BuildConfig.VERSION_NAME} log")
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(intent, "Share log file").apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
        true
    }.getOrDefault(false)
}
