package com.exo.musicplayer.data.update

import kotlinx.coroutines.runBlocking
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.file.Files
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.concurrent.thread
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AndroidAppUpdaterTest {

    private lateinit var tempDir: File

    @BeforeTest
    fun setUp() {
        tempDir = Files.createTempDirectory("lucense-android-updater-test").toFile()
    }

    @AfterTest
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    @Test
    fun `url policy allows repo release HTTPS and rejects http, untrusted hosts, and http redirects`() {
        val policy = ApkUrlPolicy()
        policy.checkStart("https://github.com/Ethan-Lucent/Lucense/releases/download/v1.64.0/lucense-arm64-v8a-release.apk")

        assertFailsWith<AndroidUpdateException> {
            policy.checkStart("http://github.com/Ethan-Lucent/Lucense/releases/download/v1.64.0/a.apk")
        }
        assertFailsWith<AndroidUpdateException> {
            policy.checkStart("https://evil.example.com/a.apk")
        }
        assertFailsWith<AndroidUpdateException> {
            policy.checkStart("https://github.com/OtherUser/OtherRepo/releases/download/v1.0/a.apk")
        }
        assertFailsWith<AndroidUpdateException> {
            policy.checkHop("http://objects.githubusercontent.com/some-file.apk")
        }
    }

    @Test
    fun `downloadApk streams bytes, verifies sha256, reports progress, and reuses valid cache`() = runBlocking {
        val payload = ByteArray(256 * 1024) { (it % 251).toByte() }
        val sha = sha256(payload)
        var hits = 0

        withLocalByteServer(payload, onHit = { _, _ -> hits++ }) { port ->
            val base = "http://127.0.0.1:$port/releases/download/v1.65.0"
            val policy = localPolicy(base)
            val updater = AndroidAppUpdater(tempDir, policy, retryDelayMs = 0L)
            val asset = Updates.Asset("lucense-arm64-v8a-release.apk", "$base/app.apk", payload.size.toLong(), sha)

            val progressCalls = mutableListOf<Pair<Long, Long>>()
            val file = updater.downloadApk("1.65.0", asset) { done, total ->
                progressCalls += done to total
            }

            assertTrue(file.isFile)
            assertEquals(payload.toList(), file.readBytes().toList())
            assertTrue(progressCalls.isNotEmpty())
            assertEquals(payload.size.toLong() to payload.size.toLong(), progressCalls.last())
            assertEquals(1, hits)
            assertFalse(File(tempDir, "${file.name}.part").exists())
            assertFalse(File(tempDir, "${file.name}.part.meta").exists())

            // Second call reuses verified cached APK without hitting network.
            val cached = updater.findCachedValidApk("1.65.0", asset)
            assertNotNull(cached)
            updater.downloadApk("1.65.0", asset)
            assertEquals(1, hits)
        }
    }

    @Test
    fun `downloadApk resumes with HTTP Range after mid-stream drops and requests identity encoding`() = runBlocking {
        val payload = ByteArray(256 * 1024) { ((it * 31) % 251).toByte() }
        val sha = sha256(payload)
        val rangeHeaders = mutableListOf<String?>()
        val encodingHeaders = mutableListOf<String?>()
        var hit = 0

        withCustomServer { sock ->
            val headers = readRequestHeaders(sock.getInputStream())
            hit++
            rangeHeaders += headers["range"]
            encodingHeaders += headers["accept-encoding"]
            val start = parseRangeStart(headers["range"]) ?: 0
            val out = sock.getOutputStream()
            when (hit) {
                1 -> {
                    // Drop after 64 KB to simulate mobile network reset.
                    val header = "HTTP/1.1 200 OK\r\n" +
                        "Content-Length: ${payload.size}\r\n" +
                        "ETag: \"v165\"\r\n" +
                        "Connection: close\r\n\r\n"
                    out.write(header.toByteArray(Charsets.US_ASCII))
                    out.write(payload, 0, 64 * 1024)
                    out.flush()
                }
                2 -> {
                    // Serve partial chunk from start up to 160 KB, then drop again.
                    val endInclusive = payload.size - 1
                    val header = "HTTP/1.1 206 Partial Content\r\n" +
                        "Content-Range: bytes $start-$endInclusive/${payload.size}\r\n" +
                        "Content-Length: ${payload.size - start}\r\n" +
                        "ETag: \"v165\"\r\n" +
                        "Connection: close\r\n\r\n"
                    out.write(header.toByteArray(Charsets.US_ASCII))
                    out.write(payload, start, (160 * 1024) - start)
                    out.flush()
                }
                else -> {
                    // Finish remaining bytes.
                    val endInclusive = payload.size - 1
                    val header = "HTTP/1.1 206 Partial Content\r\n" +
                        "Content-Range: bytes $start-$endInclusive/${payload.size}\r\n" +
                        "Content-Length: ${payload.size - start}\r\n" +
                        "ETag: \"v165\"\r\n" +
                        "Connection: close\r\n\r\n"
                    out.write(header.toByteArray(Charsets.US_ASCII))
                    out.write(payload, start, payload.size - start)
                    out.flush()
                }
            }
        } runWithPort { port ->
            val base = "http://127.0.0.1:$port/releases/download/v1.65.0"
            val updater = AndroidAppUpdater(tempDir, localPolicy(base), retryDelayMs = 0L)
            val asset = Updates.Asset("lucense-arm64-v8a-release.apk", "$base/app.apk", payload.size.toLong(), sha)

            val file = updater.downloadApk("1.65.0", asset)
            assertEquals(3, hit)
            assertEquals(listOf(null, "bytes=${64 * 1024}-", "bytes=${160 * 1024}-"), rangeHeaders)
            assertTrue(encodingHeaders.all { it.equals("identity", ignoreCase = true) })
            assertEquals(payload.toList(), file.readBytes().toList())
            assertFalse(File(tempDir, "${file.name}.part").exists())
            assertFalse(File(tempDir, "${file.name}.part.meta").exists())
        }
    }

    @Test
    fun `downloadApk auto-retries once after corrupted sha256 payload`() = runBlocking {
        val validPayload = ByteArray(32 * 1024) { (it % 199).toByte() }
        val corruptPayload = validPayload.copyOf().also { it[100] = (it[100].toInt() xor 0xFF).toByte() }
        val sha = sha256(validPayload)
        var hit = 0

        withCustomServer { sock ->
            readRequestHeaders(sock.getInputStream())
            hit++
            val body = if (hit == 1) corruptPayload else validPayload
            val out = sock.getOutputStream()
            val header = "HTTP/1.1 200 OK\r\n" +
                "Content-Length: ${body.size}\r\n" +
                "Connection: close\r\n\r\n"
            out.write(header.toByteArray(Charsets.US_ASCII))
            out.write(body)
            out.flush()
        } runWithPort { port ->
            val base = "http://127.0.0.1:$port/releases/download/v1.65.0"
            val updater = AndroidAppUpdater(tempDir, localPolicy(base), retryDelayMs = 0L)
            val asset = Updates.Asset("lucense-arm64-v8a-release.apk", "$base/app.apk", validPayload.size.toLong(), sha)

            val file = updater.downloadApk("1.65.0", asset)
            assertEquals(2, hit)
            assertEquals(validPayload.toList(), file.readBytes().toList())
        }
    }

    @Test
    fun `downloadApk resets partial file when server returns 200 instead of 206 on resume`() = runBlocking {
        val payload = ByteArray(128 * 1024) { ((it * 7) % 253).toByte() }
        val sha = sha256(payload)
        var hit = 0

        withCustomServer { sock ->
            readRequestHeaders(sock.getInputStream())
            hit++
            val out = sock.getOutputStream()
            val header = "HTTP/1.1 200 OK\r\n" +
                "Content-Length: ${payload.size}\r\n" +
                "Connection: close\r\n\r\n"
            out.write(header.toByteArray(Charsets.US_ASCII))
            if (hit == 1) {
                out.write(payload, 0, 50 * 1024)
            } else {
                out.write(payload)
            }
            out.flush()
        } runWithPort { port ->
            val base = "http://127.0.0.1:$port/releases/download/v1.65.0"
            val updater = AndroidAppUpdater(tempDir, localPolicy(base), retryDelayMs = 0L)
            val asset = Updates.Asset("lucense-arm64-v8a-release.apk", "$base/app.apk", payload.size.toLong(), sha)

            val file = updater.downloadApk("1.65.0", asset)
            assertEquals(2, hit)
            assertEquals(payload.toList(), file.readBytes().toList())
        }
    }

    @Test
    fun `downloadApk rejects sha256 mismatch and size mismatch and deletes partial file`() = runBlocking {
        val payload = "not-a-valid-release".encodeToByteArray()

        withLocalByteServer(payload) { port ->
            val base = "http://127.0.0.1:$port/releases/download/v1.65.0"
            val updater = AndroidAppUpdater(tempDir, localPolicy(base), retryDelayMs = 0L)

            val wrongHashAsset = Updates.Asset(
                "lucense-arm64-v8a-release.apk",
                "$base/bad.apk",
                payload.size.toLong(),
                "0".repeat(64)
            )
            assertFailsWith<AndroidUpdateException> {
                updater.downloadApk("1.65.0", wrongHashAsset)
            }
            assertFalse(updater.apkFileFor("1.65.0").exists())
            assertFalse(File(tempDir, "lucense-1.65.0.apk.part").exists())
            assertFalse(File(tempDir, "lucense-1.65.0.apk.part.meta").exists())

            val wrongSizeAsset = Updates.Asset(
                "lucense-arm64-v8a-release.apk",
                "$base/bad.apk",
                payload.size.toLong() + 100L,
                sha256(payload)
            )
            assertFailsWith<AndroidUpdateException> {
                updater.downloadApk("1.65.0", wrongSizeAsset)
            }
            assertFalse(updater.apkFileFor("1.65.0").exists())
            assertFalse(File(tempDir, "lucense-1.65.0.apk.part").exists())
        }
    }

    @Test
    fun `validateZipArchive checks APK structure and rejects truncated archives`() {
        val validApk = File(tempDir, "valid.apk").apply {
            writeBytes(buildMinimalZip("AndroidManifest.xml" to "manifest", "classes.dex" to "dex"))
        }
        assertTrue(AndroidAppUpdater.validateZipArchive(validApk))

        val missingDex = File(tempDir, "missing-dex.apk").apply {
            writeBytes(buildMinimalZip("AndroidManifest.xml" to "manifest"))
        }
        assertFalse(AndroidAppUpdater.validateZipArchive(missingDex))

        val truncated = File(tempDir, "truncated.apk").apply {
            val full = validApk.readBytes()
            writeBytes(full.copyOf(full.size / 2))
        }
        assertFalse(AndroidAppUpdater.validateZipArchive(truncated))
    }

    @Test
    fun `cleanupStaleApks removes older or equal apks and part files while preserving newer ones`() {
        val oldApk = File(tempDir, "lucense-1.63.0.apk").apply { writeText("old") }
        val currentApk = File(tempDir, "lucense-1.64.0.apk").apply { writeText("current") }
        val partFile = File(tempDir, "lucense-1.65.0.apk.part").apply { writeText("partial") }
        val metaFile = File(tempDir, "lucense-1.65.0.apk.part.meta").apply { writeText("meta") }
        val newerApk = File(tempDir, "lucense-1.65.0.apk").apply { writeText("new") }

        val updater = AndroidAppUpdater(tempDir)
        updater.cleanupStaleApks("1.64.0")

        assertFalse(oldApk.exists())
        assertFalse(currentApk.exists())
        assertFalse(partFile.exists())
        assertFalse(metaFile.exists())
        assertTrue(newerApk.exists())

        // Mismatched cached APK is also evicted when checked against release asset metadata.
        assertNull(updater.findCachedValidApk("1.65.0", Updates.Asset("a.apk", "https://github.com/a", 999L, null)))
        assertFalse(newerApk.exists())
    }

    private fun localPolicy(base: String) = ApkUrlPolicy(
        trustedHosts = setOf("127.0.0.1"),
        plainHttpHosts = setOf("127.0.0.1"),
        startPrefixes = listOf("$base/")
    )

    private fun buildMinimalZip(vararg entries: Pair<String, String>): ByteArray {
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { zos ->
            for ((name, content) in entries) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(content.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
        }
        return bos.toByteArray()
    }

    private fun readRequestHeaders(input: java.io.InputStream): Map<String, String> {
        val reader = input.bufferedReader()
        val headers = LinkedHashMap<String, String>()
        reader.readLine() // request line
        while (true) {
            val line = reader.readLine() ?: break
            if (line.isEmpty()) break
            val idx = line.indexOf(':')
            if (idx > 0) {
                headers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
            }
        }
        return headers
    }

    private fun parseRangeStart(rangeHeader: String?): Int? {
        if (rangeHeader.isNullOrBlank()) return null
        return Regex("""bytes=(\d+)-""").find(rangeHeader)?.groupValues?.get(1)?.toIntOrNull()
    }

    private class ServerRunner(private val handler: (java.net.Socket) -> Unit) {
        suspend infix fun runWithPort(block: suspend (port: Int) -> Unit) {
            val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
            val worker = thread(isDaemon = true) {
                while (!server.isClosed) {
                    val client = runCatching { server.accept() }.getOrNull() ?: break
                    runCatching { client.use(handler) }
                }
            }
            try {
                block(server.localPort)
            } finally {
                runCatching { server.close() }
                worker.join(1000)
            }
        }
    }

    private fun withCustomServer(handler: (java.net.Socket) -> Unit): ServerRunner = ServerRunner(handler)

    private suspend fun withLocalByteServer(
        payload: ByteArray,
        onHit: (Map<String, String>, Int) -> Unit = { _, _ -> },
        block: suspend (port: Int) -> Unit
    ) {
        var hit = 0
        withCustomServer { sock ->
            val headers = readRequestHeaders(sock.getInputStream())
            hit++
            onHit(headers, hit)
            val out = sock.getOutputStream()
            val response = "HTTP/1.1 200 OK\r\n" +
                "Content-Length: ${payload.size}\r\n" +
                "Connection: close\r\n\r\n"
            out.write(response.toByteArray(Charsets.US_ASCII))
            out.write(payload)
            out.flush()
        } runWithPort block
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
