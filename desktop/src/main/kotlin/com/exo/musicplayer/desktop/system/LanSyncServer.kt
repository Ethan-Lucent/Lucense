package com.exo.musicplayer.desktop.system

import com.exo.musicplayer.data.sync.LanSyncProtocol
import com.exo.musicplayer.data.sync.LanSyncSnapshot
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.concurrent.thread

/**
 * Lightweight local-Wi-Fi HTTP server for bidirectional LAN sync with Lucense
 * Android and other Lucense Desktop instances.
 *
 * Uses only `java.base` ([ServerSocket]) so trimmed `jlink` installers never
 * depend on optional JDK modules like `jdk.httpserver`. Protected by an
 * ephemeral 6-digit PIN and runs only while explicitly enabled in Settings.
 */
class LanSyncServer(
    private val onSync: (incoming: LanSyncSnapshot) -> Pair<LanSyncSnapshot, String>
) {
    @Volatile private var serverSocket: ServerSocket? = null
    @Volatile private var worker: ExecutorService? = null
    @Volatile private var activePin: String = ""

    @Volatile var pin: String = ""
        private set
    @Volatile var address: String = ""
        private set

    val running: Boolean get() = serverSocket != null

    fun start(): Result<Pair<String, String>> = runCatching {
        stop()
        val generatedPin = String.format("%06d", SecureRandom().nextInt(1_000_000))
        val ss = ServerSocket(0, 8, InetAddress.getByName("0.0.0.0"))
        val exec = Executors.newSingleThreadExecutor { r ->
            Thread(r, "lucense-lan-sync-worker").apply { isDaemon = true }
        }
        serverSocket = ss
        worker = exec
        activePin = generatedPin

        val ip = detectLanIp() ?: "127.0.0.1"
        val addr = "$ip:${ss.localPort}"
        pin = generatedPin
        address = addr

        thread(isDaemon = true, name = "lucense-lan-sync-accept") {
            while (!ss.isClosed) {
                val client = runCatching { ss.accept() }.getOrNull() ?: break
                runCatching {
                    exec.execute { handleClient(client, generatedPin) }
                }.onFailure {
                    runCatching { client.close() }
                }
            }
        }
        addr to generatedPin
    }

    fun stop() {
        runCatching { serverSocket?.close() }
        serverSocket = null
        runCatching { worker?.shutdownNow() }
        worker = null
        activePin = ""
        pin = ""
        address = ""
    }

    private fun handleClient(socket: Socket, expectedPin: String) {
        socket.use { sock ->
            runCatching {
                sock.soTimeout = SOCKET_TIMEOUT_MS
                val input = BufferedInputStream(sock.getInputStream())
                val out = sock.getOutputStream()

                val requestLine = readAsciiLine(input) ?: return@use
                val parts = requestLine.split(' ', limit = 3)
                if (parts.size < 2) {
                    sendResponse(out, 400, "Bad Request", "Malformed request line")
                    return@use
                }
                val method = parts[0].uppercase(Locale.ROOT)
                val rawPath = parts[1].substringBefore('?')

                val headers = HashMap<String, String>()
                var headerBytes = requestLine.length
                while (true) {
                    val line = readAsciiLine(input) ?: break
                    if (line.isEmpty()) break
                    headerBytes += line.length
                    if (headerBytes > MAX_HEADER_BYTES) {
                        sendResponse(out, 431, "Request Header Fields Too Large", "Headers too large")
                        return@use
                    }
                    val colon = line.indexOf(':')
                    if (colon > 0) {
                        val name = line.substring(0, colon).trim().lowercase(Locale.ROOT)
                        val value = line.substring(colon + 1).trim()
                        headers[name] = value
                    }
                }

                if (headers["expect"]?.equals("100-continue", ignoreCase = true) == true) {
                    out.write("HTTP/1.1 100 Continue\r\n\r\n".toByteArray(Charsets.US_ASCII))
                    out.flush()
                }

                if (method != "POST") {
                    sendResponse(out, 405, "Method Not Allowed", "Method not allowed")
                    return@use
                }
                if (rawPath != LanSyncProtocol.PATH_SYNC) {
                    sendResponse(out, 404, "Not Found", "Unknown endpoint")
                    return@use
                }

                val providedPin = headers[LanSyncProtocol.HEADER_PIN.lowercase(Locale.ROOT)]?.trim()
                if (providedPin != expectedPin) {
                    sendResponse(out, 403, "Forbidden", "Invalid PIN")
                    return@use
                }

                val body = readBody(input, headers)
                if (body == null) {
                    sendResponse(out, 400, "Bad Request", "Missing or invalid request body")
                    return@use
                }

                val incoming = LanSyncSnapshot.fromJson(body)
                if (incoming == null) {
                    sendResponse(out, 400, "Bad Request", "Malformed sync payload")
                    return@use
                }

                val (outgoing, _) = onSync(incoming)
                val jsonBytes = outgoing.toJson().toByteArray(Charsets.UTF_8)
                val head = buildString {
                    append("HTTP/1.1 200 OK\r\n")
                    append("Content-Type: application/json; charset=UTF-8\r\n")
                    append("Content-Length: ").append(jsonBytes.size).append("\r\n")
                    append("Connection: close\r\n\r\n")
                }.toByteArray(Charsets.US_ASCII)
                out.write(head)
                out.write(jsonBytes)
                out.flush()
            }.onFailure { err ->
                runCatching {
                    sendResponse(sock.getOutputStream(), 500, "Internal Server Error", err.message ?: "Sync error")
                }
            }
        }
    }

    private fun sendResponse(out: java.io.OutputStream, code: Int, reason: String, text: String) {
        val body = text.toByteArray(Charsets.UTF_8)
        val head = buildString {
            append("HTTP/1.1 ").append(code).append(' ').append(reason).append("\r\n")
            append("Content-Type: text/plain; charset=UTF-8\r\n")
            append("Content-Length: ").append(body.size).append("\r\n")
            append("Connection: close\r\n\r\n")
        }.toByteArray(Charsets.US_ASCII)
        out.write(head)
        out.write(body)
        out.flush()
    }

    private fun readBody(input: InputStream, headers: Map<String, String>): String? {
        val transferEncoding = headers["transfer-encoding"]?.lowercase(Locale.ROOT).orEmpty()
        if ("chunked" in transferEncoding) {
            return readChunkedBody(input)?.toString(Charsets.UTF_8)
        }
        val length = headers["content-length"]?.toIntOrNull() ?: return null
        if (length < 0 || length > MAX_BODY_BYTES) return null
        val buf = ByteArray(length)
        readFully(input, buf, 0, length)
        return String(buf, Charsets.UTF_8)
    }

    private fun readChunkedBody(input: InputStream): ByteArray? {
        val out = ByteArrayOutputStream()
        while (true) {
            val sizeLine = readAsciiLine(input) ?: return null
            val chunkSize = sizeLine.substringBefore(';').trim().toIntOrNull(16) ?: return null
            if (chunkSize < 0 || out.size() + chunkSize > MAX_BODY_BYTES) return null
            if (chunkSize == 0) break
            val buf = ByteArray(chunkSize)
            readFully(input, buf, 0, chunkSize)
            out.write(buf)
            // Consume trailing CRLF after each chunk
            readAsciiLine(input)
        }
        return out.toByteArray()
    }

    private fun readFully(input: InputStream, buf: ByteArray, offset: Int, len: Int) {
        var read = 0
        while (read < len) {
            val n = input.read(buf, offset + read, len - read)
            if (n < 0) throw EOFException("Unexpected end of request stream")
            read += n
        }
    }

    private fun readAsciiLine(input: InputStream): String? {
        val out = ByteArrayOutputStream(64)
        while (true) {
            val b = input.read()
            if (b < 0) return if (out.size() == 0) null else out.toString(Charsets.US_ASCII.name())
            if (b == '\n'.code) break
            if (b != '\r'.code) {
                if (out.size() >= MAX_LINE_BYTES) throw IllegalStateException("HTTP header line too long")
                out.write(b)
            }
        }
        return out.toString(Charsets.US_ASCII.name())
    }

    private fun detectLanIp(): String? = runCatching {
        val ifaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
        val candidates = ArrayList<Pair<Int, String>>()
        for (iface in ifaces) {
            if (!iface.isUp || iface.isLoopback || iface.isVirtual) continue
            val name = iface.name.lowercase(Locale.ROOT)
            if (IGNORED_IFACE_PREFIXES.any { name.startsWith(it) }) continue
            for (addr in iface.inetAddresses.toList()) {
                if (addr is Inet4Address && !addr.isLoopbackAddress && !addr.isLinkLocalAddress) {
                    val ip = addr.hostAddress ?: continue
                    val score = when {
                        PREFERRED_IFACE_PREFIXES.any { name.startsWith(it) } && addr.isSiteLocalAddress -> 0
                        addr.isSiteLocalAddress -> 1
                        else -> 2
                    }
                    candidates += score to ip
                }
            }
        }
        candidates.minByOrNull { it.first }?.second
    }.getOrNull()

    private companion object {
        const val SOCKET_TIMEOUT_MS = 15_000
        const val MAX_LINE_BYTES = 8 * 1024
        const val MAX_HEADER_BYTES = 32 * 1024
        const val MAX_BODY_BYTES = 16 * 1024 * 1024
        val IGNORED_IFACE_PREFIXES = listOf("docker", "br-", "veth", "virbr", "vmnet", "vboxnet", "tun", "tap", "wg", "tailscale")
        val PREFERRED_IFACE_PREFIXES = listOf("wlan", "wl", "en", "eth", "wi")
    }
}
