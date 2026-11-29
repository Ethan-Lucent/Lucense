package com.exo.musicplayer.desktop.system

import com.exo.musicplayer.data.sync.LanSyncProtocol
import com.exo.musicplayer.data.sync.LanSyncSnapshot
import com.sun.net.httpserver.HttpServer
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.security.SecureRandom
import java.util.concurrent.Executors

/**
 * Lightweight local-Wi-Fi HTTP server for bidirectional LAN sync with Lucense
 * Android. Protected by an ephemeral 6-digit PIN and runs only while explicitly
 * enabled by the user in Settings → About.
 */
class LanSyncServer(
    private val onSync: (incoming: LanSyncSnapshot) -> Pair<LanSyncSnapshot, String>
) {
    @Volatile private var server: HttpServer? = null
    @Volatile var pin: String = ""
        private set
    @Volatile var address: String = ""
        private set

    val running: Boolean get() = server != null

    fun start(): Result<Pair<String, String>> = runCatching {
        stop()
        val generatedPin = String.format("%06d", SecureRandom().nextInt(1_000_000))
        val http = HttpServer.create(InetSocketAddress(0), 4)
        http.executor = Executors.newSingleThreadExecutor { r ->
            Thread(r, "lucense-lan-sync").apply { isDaemon = true }
        }
        http.createContext(LanSyncProtocol.PATH_SYNC) { exchange ->
            try {
                if (exchange.requestMethod != "POST") {
                    exchange.sendResponseHeaders(405, -1)
                    return@createContext
                }
                val providedPin = exchange.requestHeaders.getFirst(LanSyncProtocol.HEADER_PIN)?.trim()
                if (providedPin != generatedPin) {
                    val err = "Invalid PIN".toByteArray(Charsets.UTF_8)
                    exchange.sendResponseHeaders(403, err.size.toLong())
                    exchange.responseBody.use { it.write(err) }
                    return@createContext
                }
                val body = exchange.requestBody.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val incoming = LanSyncSnapshot.fromJson(body)
                if (incoming == null) {
                    val err = "Malformed sync payload".toByteArray(Charsets.UTF_8)
                    exchange.sendResponseHeaders(400, err.size.toLong())
                    exchange.responseBody.use { it.write(err) }
                    return@createContext
                }
                val (outgoing, _) = onSync(incoming)
                val outBytes = outgoing.toJson().toByteArray(Charsets.UTF_8)
                exchange.responseHeaders.add("Content-Type", "application/json; charset=UTF-8")
                exchange.sendResponseHeaders(200, outBytes.size.toLong())
                exchange.responseBody.use { it.write(outBytes) }
            } catch (t: Throwable) {
                val err = (t.message ?: "Sync error").toByteArray(Charsets.UTF_8)
                runCatching {
                    exchange.sendResponseHeaders(500, err.size.toLong())
                    exchange.responseBody.use { it.write(err) }
                }
            } finally {
                exchange.close()
            }
        }
        http.start()
        val ip = detectLanIp() ?: "127.0.0.1"
        val addr = "$ip:${http.address.port}"
        server = http
        pin = generatedPin
        address = addr
        addr to generatedPin
    }

    fun stop() {
        runCatching { server?.stop(0) }
        server = null
        pin = ""
        address = ""
    }

    private fun detectLanIp(): String? = runCatching {
        val ifaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
        for (iface in ifaces) {
            if (!iface.isUp || iface.isLoopback || iface.isVirtual) continue
            for (addr in iface.inetAddresses.toList()) {
                if (addr is Inet4Address && !addr.isLoopbackAddress && !addr.isLinkLocalAddress) {
                    return@runCatching addr.hostAddress
                }
            }
        }
        null
    }.getOrNull()
}
