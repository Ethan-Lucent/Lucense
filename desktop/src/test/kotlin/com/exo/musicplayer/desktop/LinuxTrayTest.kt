package com.exo.musicplayer.desktop

import com.exo.musicplayer.desktop.system.LinuxTray
import com.exo.musicplayer.desktop.system.Mpris
import com.exo.musicplayer.desktop.system.Platform
import org.freedesktop.dbus.DBusPath
import org.freedesktop.dbus.interfaces.Properties
import org.freedesktop.dbus.types.UInt32
import org.freedesktop.dbus.types.Variant
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.awt.image.BufferedImage
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class LinuxTrayTest {

    @Test
    fun `toArgb32Pixmap converts ARGB ints to network byte order`() {
        val img = BufferedImage(2, 1, BufferedImage.TYPE_INT_ARGB)
        img.setRGB(0, 0, 0x80112233.toInt())
        img.setRGB(1, 0, 0xFF445566.toInt())
        val pixmap = LinuxTray.toArgb32Pixmap(img)
        assertEquals(2, pixmap.width)
        assertEquals(1, pixmap.height)
        assertEquals(
            listOf(0x80.toByte(), 0x11, 0x22, 0x33, 0xFF.toByte(), 0x44, 0x55, 0x66),
            pixmap.bytes.toList()
        )
    }

    @Test
    fun `StatusNotifierItem and DBusMenu integrate over the session bus`() {
        assumeTrue(Platform.isLinux, "Linux only")
        assumeTrue(System.getenv("DBUS_SESSION_BUS_ADDRESS") != null, "needs a session bus")

        val watcherBusName = "org.kde.StatusNotifierWatcher.Test${ProcessHandle.current().pid()}n${System.nanoTime()}"
        val registered = Collections.synchronizedList(mutableListOf<String>())
        val registerLatch = CountDownLatch(1)

        val watcherBus = Mpris.sessionBus()
        watcherBus.requestBusName(watcherBusName)
        watcherBus.exportObject(LinuxTray.WATCHER_PATH, object : LinuxTray.StatusNotifierWatcher {
            override fun getObjectPath(): String = LinuxTray.WATCHER_PATH
            override fun RegisterStatusNotifierItem(service: String) {
                registered += service
                registerLatch.countDown()
            }
        })

        val calls = Collections.synchronizedList(mutableListOf<String>())
        val tray = LinuxTray(
            actions = object : LinuxTray.Actions {
                override fun onOpen() { calls += "open" }
                override fun onToggleMiniPlayer() { calls += "mini" }
                override fun onPlayPause() { calls += "playPause" }
                override fun onNext() { calls += "next" }
                override fun onPrevious() { calls += "previous" }
                override fun onVolumeScroll(delta: Int) { calls += "scroll:$delta" }
                override fun onQuit() { calls += "quit" }
            },
            watcherService = watcherBusName
        )

        try {
            val started = tray.start()
            tray.problem?.printStackTrace()
            assertTrue(started, "LinuxTray failed to start: ${tray.problem}")
            assertTrue(registerLatch.await(5, TimeUnit.SECONDS), "Watcher never received registration")
            val itemBusName = registered.single()
            assertTrue(itemBusName.startsWith("org.kde.StatusNotifierItem-"), itemBusName)

            val client = Mpris.sessionBus()
            try {
                val sniProps = client.getRemoteObject(itemBusName, LinuxTray.SNI_PATH, Properties::class.java)
                val allSni = sniProps.GetAll(LinuxTray.SNI_IFACE)
                assertEquals("lucense", allSni["Id"]?.value)
                assertEquals("ApplicationStatus", allSni["Category"]?.value)
                assertEquals("Active", allSni["Status"]?.value)
                assertEquals(LinuxTray.MENU_PATH, (allSni["Menu"]?.value as? DBusPath)?.path)
                assertFalse((allSni["IconPixmap"]?.value as? List<*>)?.isEmpty() ?: true)

                val sni = client.getRemoteObject(itemBusName, LinuxTray.SNI_PATH, LinuxTray.StatusNotifierItem::class.java)
                sni.Activate(10, 20)
                sni.SecondaryActivate(10, 20)
                sni.Scroll(15, "vertical")
                assertEquals(listOf("open", "playPause", "scroll:15"), calls.toList())
                calls.clear()

                tray.update(
                    LinuxTray.State(
                        trackTitle = "Nightcall",
                        trackArtist = "Kavinsky",
                        playing = true,
                        miniPlayer = true
                    )
                )

                val menu = client.getRemoteObject(itemBusName, LinuxTray.MENU_PATH, LinuxTray.DBusMenu::class.java)
                val layout = menu.GetLayout(0, -1, emptyList())
                @Suppress("UNCHECKED_CAST")
                val children = layout.item.children.mapNotNull { v ->
                    when (val raw = v.value) {
                        is LinuxTray.MenuItem -> raw
                        is Array<*> -> LinuxTray.MenuItem(
                            raw[0] as Int,
                            raw[1] as Map<String, Variant<*>>,
                            raw[2] as List<Variant<*>>
                        )
                        else -> null
                    }
                }
                val labels = children.mapNotNull { it.properties["label"]?.value as? String }
                assertTrue(labels.any { it.contains("Nightcall") && it.contains("Kavinsky") }, labels.toString())
                assertTrue("Pause" in labels, labels.toString())

                val miniItem = assertNotNull(children.firstOrNull { it.properties["label"]?.value == "Mini player" })
                assertEquals(1, miniItem.properties["toggle-state"]?.value)

                val nextItem = assertNotNull(children.firstOrNull { it.properties["label"]?.value == "Next" })
                menu.Event(nextItem.id, "clicked", Variant(""), UInt32(0))
                menu.Event(miniItem.id, "clicked", Variant(""), UInt32(0))
                assertEquals(listOf("next", "mini"), calls.toList())
            } finally {
                runCatching { client.close() }
            }
        } finally {
            tray.stop()
            runCatching { watcherBus.unExportObject(LinuxTray.WATCHER_PATH) }
            runCatching { watcherBus.releaseBusName(watcherBusName) }
            runCatching { watcherBus.close() }
        }
    }

    @Test
    fun `start closes opened bus cleanly when watcher registration fails`() {
        assumeTrue(Platform.isLinux, "Linux only")
        assumeTrue(System.getenv("DBUS_SESSION_BUS_ADDRESS") != null, "needs a session bus")

        var opened: org.freedesktop.dbus.connections.impl.DBusConnection? = null
        val tray = LinuxTray(
            actions = object : LinuxTray.Actions {
                override fun onOpen() = Unit
                override fun onToggleMiniPlayer() = Unit
                override fun onPlayPause() = Unit
                override fun onNext() = Unit
                override fun onPrevious() = Unit
                override fun onQuit() = Unit
            },
            connect = { Mpris.sessionBus().also { opened = it } },
            watcherService = "org.kde.StatusNotifierWatcher.DefinitelyAbsent${System.nanoTime()}"
        )
        assertFalse(tray.start())
        assertFalse(tray.running)
        assertNotNull(tray.problem)
        assertNotNull(opened)
        assertFalse(opened!!.isConnected, "Failed start() must close the opened D-Bus connection")
    }
}
