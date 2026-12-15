package com.exo.musicplayer.data.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.exo.musicplayer.data.net.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URI
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

/** A failure during APK download, verification, or installer launch. */
class AndroidUpdateException(message: String) : IOException(message)

/**
 * Enforces HTTPS-only release downloads starting exclusively from Lucense's GitHub
 * release assets, following redirects manually so HTTP downgrades are rejected.
 */
data class ApkUrlPolicy(
    val trustedHosts: Set<String> = setOf("github.com", "api.github.com"),
    val plainHttpHosts: Set<String> = emptySet(),
    val startPrefixes: List<String> = listOf(
        "https://github.com/${Updates.REPOSITORY}/releases/download/"
    )
) {
    fun checkHop(url: String): URI {
        val uri = runCatching { URI(url) }.getOrNull()
            ?: throw AndroidUpdateException("Invalid update URL.")
        val host = uri.host?.lowercase()
            ?: throw AndroidUpdateException("Missing host in update URL.")
        when (uri.scheme?.lowercase()) {
            "https" -> Unit
            "http" -> if (host !in plainHttpHosts) {
                throw AndroidUpdateException("Refused insecure HTTP redirect to $host.")
            }
            else -> throw AndroidUpdateException("Unsupported URL scheme for update.")
        }
        return uri
    }

    fun checkStart(url: String): URI {
        val uri = checkHop(url)
        val host = uri.host.lowercase()
        if (host !in trustedHosts) {
            throw AndroidUpdateException("Refused update download from untrusted host $host.")
        }
        if (startPrefixes.isNotEmpty() && startPrefixes.none { url.startsWith(it) }) {
            throw AndroidUpdateException("Refused update download outside Lucense releases.")
        }
        return uri
    }
}

/**
 * Downloads, verifies (size, SHA-256, and package identity), caches, and hands off
 * Lucense Android APKs to the system package installer.
 */
class AndroidAppUpdater(
    private val updatesDir: File,
    private val policy: ApkUrlPolicy = ApkUrlPolicy(),
    private val apkValidator: (File) -> Boolean = { true }
) {
    constructor(context: Context) : this(
        updatesDir = File(context.cacheDir, "updates"),
        policy = ApkUrlPolicy(),
        apkValidator = { file -> validateApkForPackage(context, file) }
    )

    fun apkFileFor(version: String): File {
        val match = VERSION_REGEX.matchEntire(version.trim())
            ?: throw AndroidUpdateException("Invalid version format: $version")
        return File(updatesDir, "lucense-${match.value}.apk")
    }

    fun findCachedValidApk(version: String, asset: Updates.Asset): File? {
        val file = runCatching { apkFileFor(version) }.getOrNull() ?: return null
        if (!file.isFile) return null
        if (asset.size > 0 && file.length() != asset.size) {
            file.delete()
            return null
        }
        if (asset.sha256 != null && sha256Hex(file) != asset.sha256) {
            file.delete()
            return null
        }
        if (!apkValidator(file)) {
            file.delete()
            return null
        }
        return file
    }

    suspend fun downloadApk(
        version: String,
        asset: Updates.Asset,
        proxy: Proxy? = null,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> }
    ): File = withContext(Dispatchers.IO) {
        findCachedValidApk(version, asset)?.let { cached ->
            val len = cached.length()
            onProgress(len, len)
            return@withContext cached
        }

        if (!updatesDir.exists() && !updatesDir.mkdirs()) {
            throw AndroidUpdateException("Couldn't create update cache directory.")
        }
        val target = apkFileFor(version)
        val partFile = File(updatesDir, "${target.name}.part")
        partFile.delete()

        var connection: HttpURLConnection? = null
        try {
            connection = openFollowing(asset.url, proxy)
            val code = connection.responseCode
            if (code !in 200..299) {
                throw AndroidUpdateException("Download failed (HTTP $code).")
            }
            val headerLength = connection.contentLengthLong
            val expectedTotal = when {
                asset.size > 0 -> asset.size
                headerLength > 0 -> headerLength
                else -> -1L
            }

            val digest = MessageDigest.getInstance("SHA-256")
            var downloaded = 0L
            var lastReportMs = 0L
            var lastReportBytes = 0L

            onProgress(0L, expectedTotal)

            val activeConnection = connection
            coroutineScope {
                val watcher = launch(Dispatchers.IO) {
                    try {
                        awaitCancellation()
                    } finally {
                        runCatching { activeConnection.disconnect() }
                    }
                }
                try {
                    activeConnection.inputStream.use { input ->
                        FileOutputStream(partFile).use { output ->
                            val buffer = ByteArray(16 * 1024)
                            while (true) {
                                coroutineContext.ensureActive()
                                val read = input.read(buffer)
                                if (read < 0) break
                                if (read == 0) continue
                                output.write(buffer, 0, read)
                                digest.update(buffer, 0, read)
                                downloaded += read
                                val now = System.currentTimeMillis()
                                if (now - lastReportMs >= PROGRESS_INTERVAL_MS ||
                                    downloaded - lastReportBytes >= PROGRESS_STEP_BYTES
                                ) {
                                    lastReportMs = now
                                    lastReportBytes = downloaded
                                    onProgress(downloaded, expectedTotal)
                                }
                            }
                            output.flush()
                        }
                    }
                } finally {
                    watcher.cancel()
                }
            }

            coroutineContext.ensureActive()
            if (asset.size > 0 && downloaded != asset.size) {
                throw AndroidUpdateException(
                    "Downloaded file size mismatch ($downloaded of ${asset.size} bytes)."
                )
            }
            val actualSha256 = digest.digest().joinToString("") { "%02x".format(it) }
            if (asset.sha256 != null && !actualSha256.equals(asset.sha256, ignoreCase = true)) {
                throw AndroidUpdateException("Update integrity check (SHA-256) failed.")
            }
            if (!apkValidator(partFile)) {
                throw AndroidUpdateException("Downloaded file is not a valid Lucense APK.")
            }

            moveIntoPlace(partFile, target)
            val finalSize = target.length()
            onProgress(finalSize, finalSize)
            target
        } catch (t: Throwable) {
            partFile.delete()
            if (t is AndroidUpdateException) throw t
            if (t is kotlinx.coroutines.CancellationException) throw t
            throw AndroidUpdateException(t.message ?: "Update download failed.")
        } finally {
            runCatching { connection?.disconnect() }
        }
    }

    /** Deletes leftover `.part` transfers and cached APKs older than or equal to [currentVersion]. */
    fun cleanupStaleApks(currentVersion: String) {
        val children = updatesDir.listFiles() ?: return
        for (file in children) {
            val name = file.name
            if (name.endsWith(".part")) {
                file.delete()
                continue
            }
            val match = CACHED_APK_REGEX.matchEntire(name) ?: continue
            val version = match.groupValues[1]
            if (!Updates.isNewer(version, currentVersion)) {
                file.delete()
            }
        }
    }

    private fun openFollowing(startUrl: String, proxy: Proxy?): HttpURLConnection {
        policy.checkStart(startUrl)
        var current = startUrl
        repeat(MAX_REDIRECTS + 1) {
            val connection = openSingle(current, proxy)
            val code = try {
                connection.responseCode
            } catch (e: IOException) {
                connection.disconnect()
                throw AndroidUpdateException("Couldn't reach update server: ${e.message}")
            }
            if (code !in REDIRECTS) return connection
            val location = connection.getHeaderField("Location")
            connection.disconnect()
            if (location.isNullOrBlank()) {
                throw AndroidUpdateException("Update server returned an empty redirect.")
            }
            current = runCatching { URI(current).resolve(location.trim()).toString() }
                .getOrElse { throw AndroidUpdateException("Unreadable redirect URL during update.") }
            policy.checkHop(current)
        }
        throw AndroidUpdateException("Too many redirects while downloading update.")
    }

    private fun openSingle(url: String, proxy: Proxy?): HttpURLConnection {
        policy.checkHop(url)
        val parsed = URI(url).toURL()
        val conn = (if (proxy != null) parsed.openConnection(proxy) else parsed.openConnection()) as HttpURLConnection
        return conn.apply {
            instanceFollowRedirects = false
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            useCaches = false
            setRequestProperty("User-Agent", Http.USER_AGENT)
        }
    }

    private fun moveIntoPlace(source: File, target: File) {
        runCatching {
            Files.move(source.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            return
        }
        target.delete()
        if (!source.renameTo(target)) {
            throw AndroidUpdateException("Couldn't finalize downloaded APK file.")
        }
    }

    private fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                if (read > 0) digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val MAX_REDIRECTS = 5
        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 30_000
        private const val PROGRESS_INTERVAL_MS = 120L
        private const val PROGRESS_STEP_BYTES = 128L * 1024L
        private val REDIRECTS = setOf(301, 302, 303, 307, 308)
        private val VERSION_REGEX = Regex("[0-9]+(?:\\.[0-9]+)*")
        private val CACHED_APK_REGEX = Regex("^lucense-([0-9]+(?:\\.[0-9]+)*)\\.apk$")

        fun isOnUnmeteredNetwork(context: Context): Boolean = runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return@runCatching false
            val network = cm.activeNetwork ?: return@runCatching false
            val caps = cm.getNetworkCapabilities(network) ?: return@runCatching false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        }.getOrDefault(false)

        fun canRequestPackageInstalls(context: Context): Boolean =
            Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
                context.packageManager.canRequestPackageInstalls()

        fun openUnknownAppSourcesSettings(context: Context): Boolean {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                    data = Uri.parse("package:${context.packageName}")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                if (runCatching { context.startActivity(intent) }.isSuccess) return true
            }
            val fallback = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            return runCatching { context.startActivity(fallback) }.isSuccess
        }

        fun installApk(context: Context, apkFile: File): Result<Unit> = runCatching {
            if (!apkFile.isFile) {
                throw AndroidUpdateException("Downloaded APK file is missing.")
            }
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.shared", apkFile)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                putExtra(Intent.EXTRA_NOT_UNKNOWN_SOURCE, true)
            }
            context.startActivity(intent)
        }

        fun formatMegabytes(bytes: Long): String {
            if (bytes <= 0L) return ""
            return if (bytes < 1024L * 1024L) {
                "${(bytes / 1024L).coerceAtLeast(1L)} KB"
            } else {
                String.format(java.util.Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
            }
        }

        @Suppress("DEPRECATION")
        private fun validateApkForPackage(context: Context, file: File): Boolean = runCatching {
            val pm = context.packageManager
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageArchiveInfo(file.absolutePath, PackageManager.PackageInfoFlags.of(0L))
            } else {
                pm.getPackageArchiveInfo(file.absolutePath, 0)
            }
            info?.packageName == context.packageName
        }.getOrDefault(false)
    }
}
