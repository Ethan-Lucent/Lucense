package com.exo.musicplayer.desktop

import com.exo.musicplayer.data.sync.LanSyncProtocol
import com.exo.musicplayer.data.sync.LanSyncSnapshot
import com.exo.musicplayer.data.sync.ListeningPartyProtocol
import com.exo.musicplayer.data.sync.PartyAction
import com.exo.musicplayer.data.sync.PartyCommand
import com.exo.musicplayer.data.sync.PartyStateSnapshot
import com.exo.musicplayer.desktop.library.DesktopTrack
import com.exo.musicplayer.desktop.system.LanSyncServer
import com.exo.musicplayer.desktop.system.ListeningPartyHost
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ListeningPartyServerTest {

    @Test
    fun `LanSyncServer handles concurrent party guests range streaming covers commands leave and sync`() {
        val tempAudio = File.createTempFile("lucense-party-test", ".mp3")
        val audioBytes = ByteArray(1024) { idx -> (idx % 251).toByte() }
        tempAudio.writeBytes(audioBytes)
        val coverBytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 1, 2, 3, 4, 5)
        val track = DesktopTrack(
            file = tempAudio,
            title = "Veridis Quo",
            artist = "Daft Punk",
            album = "Discovery",
            durationMs = 345_000L,
            trackNumber = 11,
            year = 2001,
            sizeBytes = audioBytes.size.toLong()
        )
        val receivedCmd = AtomicReference<PartyCommand?>()
        val hostPlaying = AtomicBoolean(true)

        val host = ListeningPartyHost(
            hostName = { "Host PC" },
            addressProvider = { "127.0.0.1:0" },
            currentTrack = { track },
            nextTrack = { null },
            isPlaying = { hostPlaying.get() },
            positionMs = { 42_000L },
            playbackSpeed = { 1.0f },
            coverBytesProvider = { coverBytes },
            onCommand = { cmd -> receivedCmd.set(cmd) }
        )

        val server = LanSyncServer(
            onSync = { incoming ->
                LanSyncSnapshot("Host PC", tracks = emptyList(), playlists = incoming.playlists) to "ok"
            },
            partyHandler = host
        )

        try {
            val (addr, pin) = server.start().getOrThrow()
            val port = addr.substringAfterLast(':').toInt()
            host.start()

            // 1. Wrong PIN is rejected across all party endpoints.
            val wrongPin = if (pin == "000000") "999999" else "000000"
            for (path in listOf(
                ListeningPartyProtocol.PATH_STATE,
                "${ListeningPartyProtocol.PATH_AUDIO}?trackId=anything",
                "${ListeningPartyProtocol.PATH_COVER}?trackId=anything",
                ListeningPartyProtocol.PATH_COMMAND,
                ListeningPartyProtocol.PATH_LEAVE
            )) {
                val method = if (path == ListeningPartyProtocol.PATH_COMMAND || path == ListeningPartyProtocol.PATH_LEAVE) "POST" else "GET"
                val conn = openConn("http://127.0.0.1:$port$path", method, wrongPin)
                if (method == "POST") {
                    conn.doOutput = true
                    conn.outputStream.use { it.write("{}".toByteArray()) }
                }
                assertEquals(403, conn.responseCode, "Expected 403 for wrong PIN on $path")
                conn.disconnect()
            }

            // 2. Concurrent PC and Android guests join and poll state simultaneously.
            val pool = Executors.newFixedThreadPool(2)
            val latch = CountDownLatch(2)
            val states = arrayOfNulls<PartyStateSnapshot>(2)
            try {
                val clients = listOf(
                    Triple("pc-2", "Bedroom PC", "Desktop"),
                    Triple("phone-1", "Pixel 9", "Android")
                )
                clients.forEachIndexed { idx, (cid, cname, plat) ->
                    pool.submit {
                        try {
                            val conn = openConn("http://127.0.0.1:$port${ListeningPartyProtocol.PATH_STATE}", "GET", pin)
                            conn.setRequestProperty(ListeningPartyProtocol.HEADER_CLIENT_ID, cid)
                            conn.setRequestProperty(ListeningPartyProtocol.HEADER_CLIENT_NAME, cname)
                            conn.setRequestProperty(ListeningPartyProtocol.HEADER_PLATFORM, plat)
                            assertEquals(200, conn.responseCode)
                            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                            conn.disconnect()
                            states[idx] = PartyStateSnapshot.fromJson(body)
                        } finally {
                            latch.countDown()
                        }
                    }
                }
                assertTrue(latch.await(5, TimeUnit.SECONDS))
            } finally {
                pool.shutdownNow()
            }

            // Poll once more so both clients are guaranteed visible together.
            val checkConn = openConn("http://127.0.0.1:$port${ListeningPartyProtocol.PATH_STATE}", "GET", pin)
            checkConn.setRequestProperty(ListeningPartyProtocol.HEADER_CLIENT_ID, "pc-2")
            checkConn.setRequestProperty(ListeningPartyProtocol.HEADER_CLIENT_NAME, "Bedroom PC")
            checkConn.setRequestProperty(ListeningPartyProtocol.HEADER_PLATFORM, "Desktop")
            assertEquals(200, checkConn.responseCode)
            val state = PartyStateSnapshot.fromJson(checkConn.inputStream.bufferedReader().use { it.readText() })
            checkConn.disconnect()

            assertNotNull(state)
            assertTrue(state.active)
            assertFalse(state.allowGuestControl)
            assertEquals(2, state.listeners.size)
            assertTrue(state.listeners.any { it.id == "pc-2" && it.platform == "Desktop" })
            assertTrue(state.listeners.any { it.id == "phone-1" && it.platform == "Android" })
            val trackId = state.track?.trackId
            assertNotNull(trackId)

            // 3. Audio streaming: full GET, HEAD, Byte Range 206, invalid range 416, unknown trackId 404.
            val fullConn = openConn("http://127.0.0.1:$port${ListeningPartyProtocol.PATH_AUDIO}?trackId=$trackId", "GET", pin)
            assertEquals(200, fullConn.responseCode)
            assertEquals("bytes", fullConn.getHeaderField("Accept-Ranges"))
            assertContentEquals(audioBytes, fullConn.inputStream.readBytes())
            fullConn.disconnect()

            val headConn = openConn("http://127.0.0.1:$port${ListeningPartyProtocol.PATH_AUDIO}?trackId=$trackId", "HEAD", pin)
            assertEquals(200, headConn.responseCode)
            assertEquals(audioBytes.size.toString(), headConn.getHeaderField("Content-Length"))
            assertEquals(0, headConn.inputStream.readBytes().size)
            headConn.disconnect()

            val rangeConn = openConn("http://127.0.0.1:$port${ListeningPartyProtocol.PATH_AUDIO}?trackId=$trackId", "GET", pin)
            rangeConn.setRequestProperty("Range", "bytes=10-29")
            assertEquals(206, rangeConn.responseCode)
            assertEquals("bytes 10-29/${audioBytes.size}", rangeConn.getHeaderField("Content-Range"))
            assertContentEquals(audioBytes.copyOfRange(10, 30), rangeConn.inputStream.readBytes())
            rangeConn.disconnect()

            val badRangeConn = openConn("http://127.0.0.1:$port${ListeningPartyProtocol.PATH_AUDIO}?trackId=$trackId", "GET", pin)
            badRangeConn.setRequestProperty("Range", "bytes=9999-10010")
            assertEquals(416, badRangeConn.responseCode)
            badRangeConn.disconnect()

            val missingTrackConn = openConn("http://127.0.0.1:$port${ListeningPartyProtocol.PATH_AUDIO}?trackId=../../etc/passwd", "GET", pin)
            assertEquals(404, missingTrackConn.responseCode)
            missingTrackConn.disconnect()

            // 4. Cover art streaming.
            val coverConn = openConn("http://127.0.0.1:$port${ListeningPartyProtocol.PATH_COVER}?trackId=$trackId", "GET", pin)
            assertEquals(200, coverConn.responseCode)
            assertEquals("image/png", coverConn.getHeaderField("Content-Type"))
            assertContentEquals(coverBytes, coverConn.inputStream.readBytes())
            coverConn.disconnect()

            // 5. Commands are blocked when allowGuestControl is false, and accepted when true.
            val lockedCmdConn = openConn("http://127.0.0.1:$port${ListeningPartyProtocol.PATH_COMMAND}", "POST", pin)
            lockedCmdConn.doOutput = true
            lockedCmdConn.outputStream.use { it.write(PartyCommand(PartyAction.NEXT).toJson().toByteArray()) }
            assertEquals(403, lockedCmdConn.responseCode)
            lockedCmdConn.disconnect()

            host.allowGuestControl = true
            val okCmdConn = openConn("http://127.0.0.1:$port${ListeningPartyProtocol.PATH_COMMAND}", "POST", pin)
            okCmdConn.doOutput = true
            okCmdConn.setRequestProperty(ListeningPartyProtocol.HEADER_CLIENT_ID, "phone-1")
            okCmdConn.outputStream.use { it.write(PartyCommand(PartyAction.SEEK, 77_000L).toJson().toByteArray()) }
            assertEquals(200, okCmdConn.responseCode)
            okCmdConn.disconnect()
            assertEquals(PartyAction.SEEK, receivedCmd.get()?.action)
            assertEquals(77_000L, receivedCmd.get()?.positionMs)

            // 6. Leave removes that client immediately.
            val leaveConn = openConn("http://127.0.0.1:$port${ListeningPartyProtocol.PATH_LEAVE}", "POST", pin)
            leaveConn.doOutput = true
            leaveConn.setRequestProperty(ListeningPartyProtocol.HEADER_CLIENT_ID, "phone-1")
            leaveConn.outputStream.use { it.write(ByteArray(0)) }
            assertEquals(200, leaveConn.responseCode)
            leaveConn.disconnect()
            assertEquals(listOf("pc-2"), host.currentListeners().map { it.id })

            // 7. Existing /lucense/sync still works on the same server.
            val syncConn = openConn("http://127.0.0.1:$port${LanSyncProtocol.PATH_SYNC}", "POST", pin)
            syncConn.doOutput = true
            syncConn.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            syncConn.outputStream.use { it.write(LanSyncSnapshot("Phone").toJson().toByteArray()) }
            assertEquals(200, syncConn.responseCode)
            syncConn.disconnect()
        } finally {
            host.stop()
            server.stop()
            tempAudio.delete()
        }
    }

    private fun openConn(url: String, method: String, pin: String): HttpURLConnection =
        (URI(url).toURL().openConnection() as HttpURLConnection).apply {
            requestMethod = method
            setRequestProperty(LanSyncProtocol.HEADER_PIN, pin)
        }
}
