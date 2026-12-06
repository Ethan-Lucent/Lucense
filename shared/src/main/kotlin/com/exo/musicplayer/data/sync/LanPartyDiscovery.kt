package com.exo.musicplayer.data.sync

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import kotlin.concurrent.thread

/**
 * Lightweight UDP discovery responder running while a Desktop instance is
 * hosting a Listening Party. Replies with host name, IP:port, listener count,
 * and now-playing title — never broadcasts the 6-digit PIN.
 */
class LanPartyBeacon(
    private val infoProvider: () -> DiscoveredParty?
) {
    @Volatile private var socket: DatagramSocket? = null
    @Volatile private var running = false

    fun start() {
        stop()
        runCatching {
            val sock = DatagramSocket(null).apply {
                reuseAddress = true
                bind(InetSocketAddress(ListeningPartyProtocol.DISCOVERY_PORT))
            }
            socket = sock
            running = true
            thread(isDaemon = true, name = "lucense-party-beacon") {
                val buf = ByteArray(512)
                while (running && !sock.isClosed) {
                    val packet = DatagramPacket(buf, buf.size)
                    val received = runCatching {
                        sock.receive(packet)
                        true
                    }.getOrDefault(false)
                    if (!received) break
                    val msg = String(packet.data, packet.offset, packet.length, Charsets.UTF_8).trim()
                    if (msg != ListeningPartyProtocol.DISCOVERY_PROBE) continue
                    val info = infoProvider() ?: continue
                    val replyBytes = info.toJson().toByteArray(Charsets.UTF_8)
                    val reply = DatagramPacket(replyBytes, replyBytes.size, packet.socketAddress)
                    runCatching { sock.send(reply) }
                }
            }
        }
    }

    fun stop() {
        running = false
        runCatching { socket?.close() }
        socket = null
    }
}

/**
 * Scans the local LAN for active Lucense Listening Party hosts via UDP broadcast.
 */
object LanPartyScanner {
    fun scan(timeoutMs: Long = 1_200L): List<DiscoveredParty> = runCatching {
        val results = LinkedHashMap<String, DiscoveredParty>()
        DatagramSocket().use { sock ->
            sock.broadcast = true
            sock.soTimeout = 250

            val probeBytes = ListeningPartyProtocol.DISCOVERY_PROBE.toByteArray(Charsets.UTF_8)
            val targets = LinkedHashSet<InetAddress>()
            runCatching { targets.add(InetAddress.getByName("255.255.255.255")) }
            runCatching {
                val ifaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                for (iface in ifaces) {
                    if (!iface.isUp || iface.isLoopback || iface.isVirtual) continue
                    for (ifaceAddr in iface.interfaceAddresses) {
                        ifaceAddr.broadcast?.let { targets.add(it) }
                    }
                }
            }

            for (addr in targets) {
                val pkt = DatagramPacket(
                    probeBytes,
                    probeBytes.size,
                    addr,
                    ListeningPartyProtocol.DISCOVERY_PORT
                )
                runCatching { sock.send(pkt) }
            }

            val deadline = System.currentTimeMillis() + timeoutMs.coerceAtLeast(250L)
            val recvBuf = ByteArray(2048)
            while (System.currentTimeMillis() < deadline) {
                val pkt = DatagramPacket(recvBuf, recvBuf.size)
                val got = runCatching {
                    sock.receive(pkt)
                    true
                }.getOrDefault(false)
                if (!got) continue
                val json = String(pkt.data, pkt.offset, pkt.length, Charsets.UTF_8)
                val parsed = DiscoveredParty.fromJson(json) ?: continue
                results[parsed.address] = parsed
            }
        }
        results.values.toList()
    }.getOrDefault(emptyList())
}
