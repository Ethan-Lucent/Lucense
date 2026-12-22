package com.exo.musicplayer.data.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URI
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.Properties
import java.util.zip.ZipFile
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
 * Downloads (with resumable HTTP `Range` requests and automatic retries), verifies
 * (exact size, on-disk SHA-256, ZIP integrity, package name, and signing certificate),
 * stores in persistent app files storage, and installs Lucense Android APKs via
 * `PackageInstaller.Session` (with `ACTION_VIEW` + `FileProvider` fallback).
 */
class AndroidAppUpdater(
    private val updatesDir: File,
    private val policy: ApkUrlPolicy = ApkUrlPolicy(),
    private val apkValidator: (File) -> Boolean = { true },
    private val legacyCacheDir: File? = null,
    private val retryDelayMs: Long = DEFAULT_RETRY_DELAY_MS
) {
    constructor(context: Context) : this(
        updatesDir = File(context.filesDir, "updates"),
        policy = ApkUrlPolicy(),
        apkValidator = { file -> validateApkForPackage(context, file) },
        legacyCacheDir = File(context.cacheDir, "updates")
    )

    sealed interface InstallSessionEvent {
        data object Success : InstallSessionEvent
        data object Aborted : InstallSessionEvent
        data class Failed(val status: Int, val message: String) : InstallSessionEvent
    }

    private data class ResumeMeta(
        val url: String,
        val etag: String?,
        val lastModified: String?,
        val expectedSize: Long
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
        if (asset.sha256 != null && !sha256Hex(file).equals(asset.sha256, ignoreCase = true)) {
            file.delete()
            return null
        }
        if (!apkValidator(file)) {
            file.delete()
            return null
        }
        return file
    }

    private val downloadMutex = Mutex()

    suspend fun downloadApk(
        version: String,
        asset: Updates.Asset,
        proxy: Proxy? = null,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> }
    ): File = withContext(Dispatchers.IO) {
        downloadMutex.withLock {
            downloadApkLocked(version, asset, proxy, onProgress)
        }
    }

    private suspend fun downloadApkLocked(
        version: String,
        asset: Updates.Asset,
        proxy: Proxy? = null,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> }
    ): File {
        findCachedValidApk(version, asset)?.let { cached ->
            val len = cached.length()
            onProgress(len, len)
            return cached
        }

        if (!updatesDir.exists() && !updatesDir.mkdirs()) {
            throw AndroidUpdateException("Couldn't create update storage directory.")
        }
        val target = apkFileFor(version)
        val partFile = File(updatesDir, "${target.name}.part")
        val metaFile = File(updatesDir, "${partFile.name}.meta")

        var expectedTotal = if (asset.size > 0L) asset.size else -1L
        var meta = readMeta(metaFile)?.takeIf {
            it.url == asset.url &&
                (expectedTotal <= 0L || it.expectedSize <= 0L || it.expectedSize == expectedTotal)
        }
        if (meta == null || !partFile.isFile || (expectedTotal > 0L && partFile.length() > expectedTotal)) {
            deletePartAndMeta(partFile, metaFile)
            meta = null
        }

        var checksumRetries = 0
        var overshootRetries = 0
        var attempt = 0
        var lastError: Throwable? = null

        while (attempt < MAX_DOWNLOAD_ATTEMPTS) {
            coroutineContext.ensureActive()
            if (attempt > 0 && retryDelayMs > 0L) {
                val backoff = retryDelayMs * (1L shl (attempt - 1).coerceAtMost(4))
                delay(backoff)
            }
            attempt++

            var connection: HttpURLConnection? = null
            var shouldRetry = false
            try {
                val existingLen = if (partFile.isFile && meta != null) partFile.length() else 0L
                val resumeOffset = if (existingLen > 0L && (expectedTotal <= 0L || existingLen < expectedTotal)) {
                    existingLen
                } else {
                    0L
                }
                val ifRange = meta?.etag?.takeIf { it.isNotBlank() }
                    ?: meta?.lastModified?.takeIf { it.isNotBlank() }

                // Skip network leg if we already have the exact expected size on disk.
                if (!(expectedTotal > 0L && partFile.isFile && partFile.length() == expectedTotal && meta != null)) {
                    connection = openFollowing(
                        startUrl = asset.url,
                        proxy = proxy,
                        rangeStart = resumeOffset,
                        ifRange = ifRange
                    )
                    val code = connection.responseCode
                    val append: Boolean
                    val startOffset: Long

                    when (code) {
                        HttpURLConnection.HTTP_PARTIAL -> {
                            val cr = parseContentRange(connection.getHeaderField("Content-Range"))
                            val rangeMatches = cr != null &&
                                cr.start == resumeOffset &&
                                (asset.size <= 0L || cr.total <= 0L || cr.total == asset.size)
                            if (!rangeMatches) {
                                deletePartAndMeta(partFile, metaFile)
                                meta = null
                                shouldRetry = true
                                throw AndroidUpdateException("Server returned an unexpected byte range; restarting download.")
                            }
                            if (expectedTotal <= 0L && cr.total > 0L) {
                                expectedTotal = cr.total
                            }
                            append = true
                            startOffset = resumeOffset
                        }
                        HttpURLConnection.HTTP_OK -> {
                            val headerLength = connection.contentLengthLong
                            if (expectedTotal <= 0L && headerLength > 0L) {
                                expectedTotal = headerLength
                            }
                            append = false
                            startOffset = 0L
                        }
                        HTTP_RANGE_NOT_SATISFIABLE -> {
                            if (asset.size > 0L && partFile.isFile && partFile.length() == asset.size) {
                                connection.disconnect()
                                connection = null
                                append = true
                                startOffset = asset.size
                            } else {
                                deletePartAndMeta(partFile, metaFile)
                                meta = null
                                shouldRetry = true
                                throw AndroidUpdateException("Resume position rejected by server; restarting download.")
                            }
                        }
                        HttpURLConnection.HTTP_CLIENT_TIMEOUT, HTTP_TOO_MANY_REQUESTS, in 500..599 -> {
                            shouldRetry = true
                            throw AndroidUpdateException("Download interrupted (HTTP $code).")
                        }
                        else -> {
                            throw AndroidUpdateException("Download failed (HTTP $code).")
                        }
                    }

                    if (connection != null) {
                        val updatedMeta = ResumeMeta(
                            url = asset.url,
                            etag = connection.getHeaderField("ETag")?.trim()?.takeIf { it.isNotEmpty() }
                                ?: meta?.etag,
                            lastModified = connection.getHeaderField("Last-Modified")?.trim()?.takeIf { it.isNotEmpty() }
                                ?: meta?.lastModified,
                            expectedSize = expectedTotal
                        )
                        meta = updatedMeta
                        writeMeta(metaFile, updatedMeta)

                        var downloaded = startOffset
                        var lastReportMs = 0L
                        var lastReportBytes = startOffset
                        onProgress(downloaded, expectedTotal)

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
                                    FileOutputStream(partFile, append).use { fos ->
                                        BufferedOutputStream(fos, IO_BUFFER_BYTES).use { output ->
                                            val buffer = ByteArray(IO_BUFFER_BYTES)
                                            while (true) {
                                                coroutineContext.ensureActive()
                                                val read = input.read(buffer)
                                                if (read < 0) break
                                                if (read == 0) continue
                                                output.write(buffer, 0, read)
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
                                        runCatching { fos.fd.sync() }
                                    }
                                }
                            } finally {
                                watcher.cancel()
                            }
                        }
                    }
                }

                coroutineContext.ensureActive()
                val actualSize = if (partFile.isFile) partFile.length() else 0L
                if (expectedTotal > 0L && actualSize < expectedTotal) {
                    shouldRetry = true
                    throw AndroidUpdateException(
                        "Download cut short ($actualSize of $expectedTotal bytes); resuming…"
                    )
                }
                if (expectedTotal > 0L && actualSize > expectedTotal) {
                    deletePartAndMeta(partFile, metaFile)
                    meta = null
                    if (overshootRetries < 1) {
                        overshootRetries++
                        shouldRetry = true
                        throw AndroidUpdateException(
                            "Downloaded file size mismatch ($actualSize of $expectedTotal bytes)."
                        )
                    }
                    throw AndroidUpdateException(
                        "Downloaded file size mismatch ($actualSize of $expectedTotal bytes)."
                    )
                }

                val actualSha256 = sha256Hex(partFile)
                if (asset.sha256 != null && !actualSha256.equals(asset.sha256, ignoreCase = true)) {
                    deletePartAndMeta(partFile, metaFile)
                    meta = null
                    if (checksumRetries < 1) {
                        checksumRetries++
                        shouldRetry = true
                        throw AndroidUpdateException("Update integrity check (SHA-256) failed; retrying…")
                    }
                    throw AndroidUpdateException("Update integrity check (SHA-256) failed.")
                }

                if (!apkValidator(partFile)) {
                    deletePartAndMeta(partFile, metaFile)
                    meta = null
                    throw AndroidUpdateException("Downloaded file is not a valid Lucense APK.")
                }

                moveIntoPlace(partFile, target)
                metaFile.delete()
                val finalSize = target.length()
                onProgress(finalSize, finalSize)
                return target
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                deletePartAndMeta(partFile, metaFile)
                throw cancel
            } catch (t: Throwable) {
                lastError = t
                val isTransientIo = t is IOException && t !is AndroidUpdateException
                val canRetry = (shouldRetry || isTransientIo) && attempt < MAX_DOWNLOAD_ATTEMPTS
                if (!canRetry) {
                    deletePartAndMeta(partFile, metaFile)
                    if (t is AndroidUpdateException) throw t
                    throw AndroidUpdateException(t.message ?: "Update download failed.")
                }
            } finally {
                runCatching { connection?.disconnect() }
            }
        }

        deletePartAndMeta(partFile, metaFile)
        val err = lastError
        if (err is AndroidUpdateException) throw err
        throw AndroidUpdateException(err?.message ?: "Update download failed.")
    }

    /** Deletes leftover `.part`/`.meta` transfers and cached APKs older than or equal to [currentVersion]. */
    fun cleanupStaleApks(currentVersion: String) {
        cleanupDir(updatesDir, currentVersion)
        val legacy = legacyCacheDir
        if (legacy != null && runCatching { legacy.canonicalPath != updatesDir.canonicalPath }.getOrDefault(true)) {
            cleanupDir(legacy, currentVersion)
        }
    }

    private fun cleanupDir(dir: File, currentVersion: String) {
        val children = dir.listFiles() ?: return
        for (file in children) {
            val name = file.name
            if (name.endsWith(".part") || name.endsWith(".part.meta")) {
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

    private fun openFollowing(
        startUrl: String,
        proxy: Proxy?,
        rangeStart: Long = 0L,
        ifRange: String? = null
    ): HttpURLConnection {
        policy.checkStart(startUrl)
        var current = startUrl
        repeat(MAX_REDIRECTS + 1) {
            val connection = openSingle(current, proxy, rangeStart, ifRange)
            val code = try {
                connection.responseCode
            } catch (e: IOException) {
                connection.disconnect()
                throw e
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

    private fun openSingle(
        url: String,
        proxy: Proxy?,
        rangeStart: Long = 0L,
        ifRange: String? = null
    ): HttpURLConnection {
        policy.checkHop(url)
        val parsed = URI(url).toURL()
        val conn = (if (proxy != null) parsed.openConnection(proxy) else parsed.openConnection()) as HttpURLConnection
        return conn.apply {
            instanceFollowRedirects = false
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            useCaches = false
            setRequestProperty("User-Agent", Http.USER_AGENT)
            setRequestProperty("Accept-Encoding", "identity")
            if (rangeStart > 0L) {
                setRequestProperty("Range", "bytes=$rangeStart-")
                if (!ifRange.isNullOrBlank()) {
                    setRequestProperty("If-Range", ifRange)
                }
            }
        }
    }

    private data class ContentRangeInfo(val start: Long, val end: Long, val total: Long)

    private fun parseContentRange(header: String?): ContentRangeInfo? {
        if (header.isNullOrBlank()) return null
        val match = CONTENT_RANGE_REGEX.matchEntire(header.trim()) ?: return null
        val start = match.groupValues[1].toLongOrNull() ?: return null
        val end = match.groupValues[2].toLongOrNull() ?: return null
        val totalRaw = match.groupValues[3]
        val total = if (totalRaw == "*") -1L else (totalRaw.toLongOrNull() ?: return null)
        return ContentRangeInfo(start, end, total)
    }

    private fun writeMeta(file: File, meta: ResumeMeta) {
        runCatching {
            val props = Properties()
            props.setProperty("url", meta.url)
            meta.etag?.let { props.setProperty("etag", it) }
            meta.lastModified?.let { props.setProperty("lastModified", it) }
            props.setProperty("expectedSize", meta.expectedSize.toString())
            FileOutputStream(file).use { out ->
                props.store(out, null)
                runCatching { out.fd.sync() }
            }
        }
    }

    private fun readMeta(file: File): ResumeMeta? = runCatching {
        if (!file.isFile) return@runCatching null
        val props = Properties()
        FileInputStream(file).use { props.load(it) }
        val url = props.getProperty("url")?.takeIf { it.isNotBlank() } ?: return@runCatching null
        val etag = props.getProperty("etag")?.takeIf { it.isNotBlank() }
        val lastModified = props.getProperty("lastModified")?.takeIf { it.isNotBlank() }
        val expectedSize = props.getProperty("expectedSize")?.toLongOrNull() ?: -1L
        ResumeMeta(url, etag, lastModified, expectedSize)
    }.getOrNull()

    private fun deletePartAndMeta(partFile: File, metaFile: File) {
        runCatching { partFile.delete() }
        runCatching { metaFile.delete() }
    }

    private fun moveIntoPlace(source: File, target: File) {
        runCatching {
            Files.move(
                source.toPath(),
                target.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING
            )
            return
        }.onFailure { err ->
            if (err !is AtomicMoveNotSupportedException) {
                // Fall through to non-atomic move/rename fallback below.
            }
        }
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
            val buffer = ByteArray(IO_BUFFER_BYTES)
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
        private const val MAX_DOWNLOAD_ATTEMPTS = 5
        private const val DEFAULT_RETRY_DELAY_MS = 1_500L
        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 30_000
        private const val IO_BUFFER_BYTES = 64 * 1024
        private const val PROGRESS_INTERVAL_MS = 120L
        private const val PROGRESS_STEP_BYTES = 128L * 1024L
        private const val HTTP_RANGE_NOT_SATISFIABLE = 416
        private const val HTTP_TOO_MANY_REQUESTS = 429
        private val REDIRECTS = setOf(301, 302, 303, 307, 308)
        private val VERSION_REGEX = Regex("[0-9]+(?:\\.[0-9]+)*")
        private val CACHED_APK_REGEX = Regex("^lucense-([0-9]+(?:\\.[0-9]+)*)\\.apk$")
        private val CONTENT_RANGE_REGEX = Regex("^bytes\\s+(\\d+)-(\\d+)/(\\d+|\\*)$", RegexOption.IGNORE_CASE)

        private val _installEvents = MutableSharedFlow<InstallSessionEvent>(extraBufferCapacity = 8)
        val installEvents: SharedFlow<InstallSessionEvent> = _installEvents.asSharedFlow()

        internal fun emitInstallEvent(event: InstallSessionEvent) {
            _installEvents.tryEmit(event)
        }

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

        /**
         * Installs [apkFile] via Android's [PackageInstaller.Session] API so bytes are streamed
         * straight into the OS staging directory and status failures return exact error codes.
         * Falls back to `ACTION_VIEW` + `FileProvider` if session setup fails synchronously.
         */
        suspend fun installApkSession(context: Context, apkFile: File): Result<Unit> = withContext(Dispatchers.IO) {
            if (!apkFile.isFile || apkFile.length() <= 0L) {
                return@withContext Result.failure(AndroidUpdateException("Downloaded APK file is missing."))
            }
            val sessionResult = runCatching {
                val appContext = context.applicationContext
                val installer = appContext.packageManager.packageInstaller
                // Abandon any stale sessions left behind by cancelled attempts.
                runCatching {
                    installer.mySessions.forEach { info ->
                        runCatching { installer.abandonSession(info.sessionId) }
                    }
                }
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                    setSize(apkFile.length())
                    setAppPackageName(appContext.packageName)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED)
                    }
                }
                val sessionId = installer.createSession(params)
                val session = installer.openSession(sessionId)
                try {
                    FileInputStream(apkFile).use { input ->
                        session.openWrite("lucense.apk", 0L, apkFile.length()).use { out ->
                            val buf = ByteArray(IO_BUFFER_BYTES)
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                if (n > 0) out.write(buf, 0, n)
                            }
                            out.flush()
                            session.fsync(out)
                        }
                    }
                    val statusIntent = Intent(appContext, ApkInstallReceiver::class.java).apply {
                        action = ApkInstallReceiver.ACTION_INSTALL_STATUS
                    }
                    val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
                    val pendingIntent = PendingIntent.getBroadcast(appContext, sessionId, statusIntent, flags)
                    session.commit(pendingIntent.intentSender)
                } catch (t: Throwable) {
                    runCatching { session.abandon() }
                    throw t
                } finally {
                    runCatching { session.close() }
                }
            }
            if (sessionResult.isSuccess) {
                sessionResult
            } else {
                installApk(context, apkFile)
            }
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

        /** Pure JVM structural integrity check for APK ZIP archives. */
        internal fun validateZipArchive(file: File): Boolean = runCatching {
            if (!file.isFile || file.length() <= 0L) return@runCatching false
            ZipFile(file).use { zip ->
                val manifest = zip.getEntry("AndroidManifest.xml") ?: return@runCatching false
                val dex = zip.getEntry("classes.dex") ?: return@runCatching false
                if (dex.isDirectory || manifest.isDirectory) return@runCatching false
                zip.getInputStream(manifest).use { ins ->
                    val buf = ByteArray(4096)
                    var total = 0
                    while (true) {
                        val n = ins.read(buf)
                        if (n < 0) break
                        total += n
                    }
                    total > 0
                }
            }
        }.getOrDefault(false)

        @Suppress("DEPRECATION")
        private fun validateApkForPackage(context: Context, file: File): Boolean = runCatching {
            if (!validateZipArchive(file)) return@runCatching false
            val pm = context.packageManager
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                PackageManager.GET_SIGNING_CERTIFICATES.toLong()
            } else {
                PackageManager.GET_SIGNATURES.toLong()
            }
            val archiveInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageArchiveInfo(file.absolutePath, PackageManager.PackageInfoFlags.of(flags))
            } else {
                pm.getPackageArchiveInfo(file.absolutePath, flags.toInt())
            } ?: return@runCatching false
            if (archiveInfo.packageName != context.packageName) return@runCatching false

            val installedInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(flags))
            } else {
                pm.getPackageInfo(context.packageName, flags.toInt())
            }
            val archiveCerts = signingCertFingerprints(archiveInfo)
            val installedCerts = signingCertFingerprints(installedInfo)
            if (installedCerts.isNotEmpty() && archiveCerts.isNotEmpty()) {
                archiveCerts.any { it in installedCerts }
            } else {
                // Some OEM ROMs omit signing certs from getPackageArchiveInfo; PackageInstaller enforces signature matching natively.
                true
            }
        }.getOrDefault(false)

        @Suppress("DEPRECATION")
        private fun signingCertFingerprints(info: PackageInfo): Set<String> {
            val certs = LinkedHashSet<ByteArray>()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val signingInfo = info.signingInfo
                if (signingInfo != null) {
                    signingInfo.apkContentsSigners?.forEach { sig -> if (sig != null) certs.add(sig.toByteArray()) }
                    signingInfo.signingCertificateHistory?.forEach { sig -> if (sig != null) certs.add(sig.toByteArray()) }
                }
            }
            if (certs.isEmpty()) {
                info.signatures?.forEach { sig -> if (sig != null) certs.add(sig.toByteArray()) }
            }
            if (certs.isEmpty()) return emptySet()
            val seen = LinkedHashSet<String>()
            for (raw in certs) {
                seen += MessageDigest.getInstance("SHA-256").digest(raw)
                    .joinToString("") { "%02x".format(it) }
            }
            return seen
        }
    }
}
