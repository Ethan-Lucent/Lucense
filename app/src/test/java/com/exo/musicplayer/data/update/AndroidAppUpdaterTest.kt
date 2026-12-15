package com.exo.musicplayer.data.update

import kotlinx.coroutines.runBlocking
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.file.Files
import java.security.MessageDigest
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

        withLocalByteServer(payload, onHit = { hits++ }) { port ->
            val base = "http://127.0.0.1:$port/releases/download/v1.65.0"
            val policy = ApkUrlPolicy(
                trustedHosts = setOf("127.0.0.1"),
                plainHttpHosts = setOf("127.0.0.1"),
                startPrefixes = listOf("$base/")
            )
            val updater = AndroidAppUpdater(tempDir, policy)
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

            // Second call reuses verified cached APK without hitting network.
            val cached = updater.findCachedValidApk("1.65.0", asset)
            assertNotNull(cached)
            updater.downloadApk("1.65.0", asset)
            assertEquals(1, hits)
        }
    }

    @Test
    fun `downloadApk rejects sha256 mismatch and size mismatch and deletes partial file`() = runBlocking {
        val payload = "not-a-valid-release".encodeToByteArray()

        withLocalByteServer(payload) { port ->
            val base = "http://127.0.0.1:$port/releases/download/v1.65.0"
            val policy = ApkUrlPolicy(
                trustedHosts = setOf("127.0.0.1"),
                plainHttpHosts = setOf("127.0.0.1"),
                startPrefixes = listOf("$base/")
            )
            val updater = AndroidAppUpdater(tempDir, policy)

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
        }
    }

    @Test
    fun `cleanupStaleApks removes older or equal apks and part files while preserving newer ones`() {
        val oldApk = File(tempDir, "lucense-1.63.0.apk").apply { writeText("old") }
        val currentApk = File(tempDir, "lucense-1.64.0.apk").apply { writeText("current") }
        val partFile = File(tempDir, "lucense-1.65.0.apk.part").apply { writeText("partial") }
        val newerApk = File(tempDir, "lucense-1.65.0.apk").apply { writeText("new") }

        val updater = AndroidAppUpdater(tempDir)
        updater.cleanupStaleApks("1.64.0")

        assertFalse(oldApk.exists())
        assertFalse(currentApk.exists())
        assertFalse(partFile.exists())
        assertTrue(newerApk.exists())

        // Mismatched cached APK is also evicted when checked against release asset metadata.
        assertNull(updater.findCachedValidApk("1.65.0", Updates.Asset("a.apk", "https://github.com/a", 999L, null)))
        assertFalse(newerApk.exists())
    }

    private inline fun withLocalByteServer(
        payload: ByteArray,
        crossinline onHit: () -> Unit = {},
        block: (port: Int) -> Unit
    ) {
        val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        val worker = thread(isDaemon = true) {
            while (!server.isClosed) {
                val client = runCatching { server.accept() }.getOrNull() ?: break
                runCatching {
                    client.use { sock ->
                        val reader = sock.getInputStream().bufferedReader()
                        while (true) {
                            val line = reader.readLine() ?: break
                            if (line.isEmpty()) break
                        }
                        onHit()
                        val out = sock.getOutputStream()
                        val headers = "HTTP/1.1 200 OK\r\n" +
                            "Content-Length: ${payload.size}\r\n" +
                            "Connection: close\r\n\r\n"
                        out.write(headers.toByteArray(Charsets.US_ASCII))
                        out.write(payload)
                        out.flush()
                    }
                }
            }
        }
        try {
            block(server.localPort)
        } finally {
            runCatching { server.close() }
            worker.join(1000)
        }
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
