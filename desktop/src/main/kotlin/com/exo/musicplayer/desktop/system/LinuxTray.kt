@file:Suppress("FunctionName") // D-Bus members are named as StatusNotifierItem and DBusMenu specify.

package com.exo.musicplayer.desktop.system

import org.freedesktop.dbus.DBusPath
import org.freedesktop.dbus.Struct
import org.freedesktop.dbus.Tuple
import org.freedesktop.dbus.annotations.DBusInterfaceName
import org.freedesktop.dbus.annotations.Position
import org.freedesktop.dbus.connections.impl.DBusConnection
import org.freedesktop.dbus.exceptions.DBusExecutionException
import org.freedesktop.dbus.interfaces.DBus
import org.freedesktop.dbus.interfaces.DBusInterface
import org.freedesktop.dbus.interfaces.Properties
import org.freedesktop.dbus.messages.DBusSignal
import org.freedesktop.dbus.types.UInt32
import org.freedesktop.dbus.types.Variant
import java.awt.image.BufferedImage
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import javax.imageio.ImageIO
import kotlin.concurrent.thread

/**
 * Native Linux system tray integration via Freedesktop/KDE `StatusNotifierItem`
 * (`org.kde.StatusNotifierItem`) and `com.canonical.dbusmenu`.
 *
 * AWT's `SystemTray` relies on the legacy XEmbed protocol, which KDE Plasma on
 * Wayland routes through `xembedsniproxy` — often producing blank/blurry icons,
 * broken click/menu positioning, and scaling glitches. Speaking SNI + DBusMenu
 * directly over the session D-Bus gives native Plasma tray icons, crisp HiDPI
 * ARGB32 pixmaps, left-click open, middle-click play/pause, scroll-wheel volume,
 * and a native Plasma context menu.
 */
class LinuxTray(
    private val actions: Actions,
    private val connect: () -> DBusConnection = { Mpris.sessionBus() },
    private val watcherService: String = KDE_WATCHER
) {

    interface Actions {
        fun onOpen()
        fun onToggleMiniPlayer()
        fun onPlayPause()
        fun onNext()
        fun onPrevious()
        fun onVolumeScroll(delta: Int) = Unit
        fun onQuit()
    }

    data class State(
        val trackTitle: String? = null,
        val trackArtist: String? = null,
        val playing: Boolean = false,
        val miniPlayer: Boolean = false
    )

    @Volatile private var connection: DBusConnection? = null
    @Volatile private var busName: String? = null
    @Volatile private var state = State()
    private val menuRevision = AtomicInteger(1)
    private val stopped = AtomicBoolean(false)
    @Volatile var problem: Throwable? = null
        private set

    val running: Boolean get() = connection != null

    @Synchronized
    fun start(): Boolean {
        if (connection != null) return true
        stopped.set(false)
        var openedBus: DBusConnection? = null
        var claimedName: String? = null
        var exportedSni = false
        var exportedMenu = false
        return runCatching {
            val bus = connect()
            openedBus = bus
            val pid = ProcessHandle.current().pid()
            val seq = INSTANCE_SEQ.incrementAndGet()
            val name = "org.kde.StatusNotifierItem-$pid-$seq"
            bus.requestBusName(name)
            claimedName = name

            val sni = ExportedSni()
            val menu = ExportedMenu()
            bus.exportObject(SNI_PATH, sni)
            exportedSni = true
            bus.exportObject(MENU_PATH, menu)
            exportedMenu = true

            // Re-register automatically if Plasma / the tray host restarts (e.g. plasmashell --replace).
            runCatching {
                bus.addSigHandler(DBus.NameOwnerChanged::class.java) { sig ->
                    val watched = sig.name == watcherService ||
                        (watcherService == KDE_WATCHER && sig.name == FDO_WATCHER)
                    if (!stopped.get() && watched && sig.newOwner.isNotBlank()) {
                        thread(name = "lucense-sni-reregister", isDaemon = true) {
                            runCatching { registerWithWatcher(bus, name, sig.name) }
                        }
                    }
                }
            }

            registerWithWatcher(bus, name)
            connection = bus
            busName = name
            problem = null
            true
        }.onFailure { err ->
            problem = err
            System.err.println("Lucense: StatusNotifier tray failed to start (${err.message})")
            stopped.set(true)
            val bus = openedBus
            if (bus != null) {
                if (exportedMenu) runCatching { bus.unExportObject(MENU_PATH) }
                if (exportedSni) runCatching { bus.unExportObject(SNI_PATH) }
                claimedName?.let { runCatching { bus.releaseBusName(it) } }
                runCatching { bus.close() }
            }
            stop()
        }.getOrDefault(false)
    }

    private fun registerWithWatcher(bus: DBusConnection, name: String, preferredService: String = watcherService) {
        val candidates = if (preferredService == KDE_WATCHER) {
            listOf(KDE_WATCHER, FDO_WATCHER)
        } else {
            listOf(preferredService)
        }
        var lastError: Throwable? = null
        for (service in candidates) {
            try {
                val watcher = bus.getRemoteObject(service, WATCHER_PATH, StatusNotifierWatcher::class.java)
                watcher.RegisterStatusNotifierItem(name)
                return
            } catch (t: Throwable) {
                lastError = t
            }
        }
        throw lastError ?: IllegalStateException("No StatusNotifierWatcher available")
    }

    fun update(next: State) {
        val prev = state
        if (prev == next) return
        state = next
        val bus = connection ?: return
        val rev = menuRevision.incrementAndGet()
        runCatching {
            bus.sendMessage(StatusNotifierItem.NewToolTip(SNI_PATH))
            bus.sendMessage(DBusMenu.LayoutUpdated(MENU_PATH, UInt32(rev.toLong()), 0))
        }
    }

    @Synchronized
    fun stop() {
        stopped.set(true)
        val bus = connection ?: return
        val name = busName
        connection = null
        busName = null
        runCatching { bus.unExportObject(MENU_PATH) }
        runCatching { bus.unExportObject(SNI_PATH) }
        if (name != null) runCatching { bus.releaseBusName(name) }
        runCatching { bus.close() }
    }

    // ---- D-Bus Structs & Tuples ----

    class IconPixmap(
        @field:Position(0) val width: Int,
        @field:Position(1) val height: Int,
        @field:Position(2) val bytes: ByteArray
    ) : Struct()

    class ToolTip(
        @field:Position(0) val iconName: String,
        @field:Position(1) val iconPixmap: List<IconPixmap>,
        @field:Position(2) val title: String,
        @field:Position(3) val description: String
    ) : Struct()

    class MenuItem(
        @field:Position(0) val id: Int,
        @field:Position(1) val properties: Map<String, Variant<*>>,
        @field:Position(2) val children: List<Variant<*>>
    ) : Struct()

    class GroupProperty(
        @field:Position(0) val id: Int,
        @field:Position(1) val properties: Map<String, Variant<*>>
    ) : Struct()

    class RemovedProperty(
        @field:Position(0) val id: Int,
        @field:Position(1) val properties: List<String>
    ) : Struct()

    class EventEntry(
        @field:Position(0) val id: Int,
        @field:Position(1) val eventId: String,
        @field:Position(2) val data: Variant<*>,
        @field:Position(3) val timestamp: UInt32
    ) : Struct()

    class LayoutReply<A, B>(
        @field:Position(0) val revision: A,
        @field:Position(1) val item: B
    ) : Tuple()

    class AboutToShowGroupReply<A, B>(
        @field:Position(0) val updatesNeeded: A,
        @field:Position(1) val idErrors: B
    ) : Tuple()

    // ---- D-Bus Interfaces ----

    @DBusInterfaceName(KDE_WATCHER)
    interface StatusNotifierWatcher : DBusInterface {
        fun RegisterStatusNotifierItem(service: String)
    }

    @DBusInterfaceName(SNI_IFACE)
    interface StatusNotifierItem : DBusInterface {
        fun ContextMenu(x: Int, y: Int)
        fun Activate(x: Int, y: Int)
        fun SecondaryActivate(x: Int, y: Int)
        fun Scroll(delta: Int, orientation: String)

        class NewTitle(path: String) : DBusSignal(path)
        class NewIcon(path: String) : DBusSignal(path)
        class NewToolTip(path: String) : DBusSignal(path)
        class NewStatus(path: String, val status: String) : DBusSignal(path, status)
    }

    @DBusInterfaceName(MENU_IFACE)
    interface DBusMenu : DBusInterface {
        fun GetLayout(parentId: Int, recursionDepth: Int, propertyNames: List<String>): LayoutReply<UInt32, MenuItem>
        fun GetGroupProperties(ids: List<Int>, propertyNames: List<String>): List<GroupProperty>
        fun GetProperty(id: Int, name: String): Variant<*>
        fun Event(id: Int, eventId: String, data: Variant<*>, timestamp: UInt32)
        fun EventGroup(events: List<EventEntry>): List<Int>
        fun AboutToShow(id: Int): Boolean
        fun AboutToShowGroup(ids: List<Int>): AboutToShowGroupReply<List<Int>, List<Int>>

        class ItemsPropertiesUpdated(
            path: String,
            val updatedProps: List<GroupProperty>,
            val removedProps: List<RemovedProperty>
        ) : DBusSignal(path, updatedProps, removedProps)

        class LayoutUpdated(
            path: String,
            val revision: UInt32,
            val parent: Int
        ) : DBusSignal(path, revision, parent)
    }

    // ---- Exported Objects ----

    private fun tooltipFor(current: State): ToolTip {
        val title = current.trackTitle?.takeIf { it.isNotBlank() } ?: "Lucense"
        val desc = when {
            current.trackTitle.isNullOrBlank() -> "No track playing"
            !current.trackArtist.isNullOrBlank() -> "${current.trackArtist} · ${if (current.playing) "Playing" else "Paused"}"
            else -> if (current.playing) "Playing" else "Paused"
        }
        return ToolTip("", emptyList(), title, desc)
    }

    private fun sniProperties(): Map<String, Variant<*>> {
        val pixmaps = trayPixmaps
        val current = state
        val iconPixmapVariant = if (pixmaps.isEmpty()) {
            Variant(emptyList<IconPixmap>(), "a(iiay)")
        } else {
            Variant(pixmaps, "a(iiay)")
        }
        return linkedMapOf(
            "Category" to Variant("ApplicationStatus"),
            "Id" to Variant("lucense"),
            "Title" to Variant("Lucense"),
            "Status" to Variant("Active"),
            "WindowId" to Variant(UInt32(0)),
            "IconName" to Variant(""),
            "IconPixmap" to iconPixmapVariant,
            "OverlayIconName" to Variant(""),
            "OverlayIconPixmap" to Variant(emptyList<IconPixmap>(), "a(iiay)"),
            "AttentionIconName" to Variant(""),
            "AttentionIconPixmap" to Variant(emptyList<IconPixmap>(), "a(iiay)"),
            "AttentionMovieName" to Variant(""),
            "ToolTip" to Variant(tooltipFor(current), "(sa(iiay)ss)"),
            "ItemIsMenu" to Variant(false),
            "Menu" to Variant(DBusPath(MENU_PATH))
        )
    }

    private inner class ExportedSni : StatusNotifierItem, Properties {
        override fun getObjectPath(): String = SNI_PATH

        override fun ContextMenu(x: Int, y: Int) = Unit

        override fun Activate(x: Int, y: Int) = actions.onOpen()

        override fun SecondaryActivate(x: Int, y: Int) = actions.onPlayPause()

        override fun Scroll(delta: Int, orientation: String) {
            if (!orientation.equals("horizontal", ignoreCase = true)) {
                actions.onVolumeScroll(delta)
            }
        }

        @Suppress("UNCHECKED_CAST")
        override fun <A : Any?> Get(interfaceName: String, propertyName: String): A {
            if (interfaceName != SNI_IFACE) throw DBusExecutionException("No such interface: $interfaceName")
            return (sniProperties()[propertyName] ?: throw DBusExecutionException("No such property: $propertyName")) as A
        }

        override fun <A : Any?> Set(interfaceName: String, propertyName: String, value: A) = Unit

        override fun GetAll(interfaceName: String): Map<String, Variant<*>> {
            if (interfaceName != SNI_IFACE) throw DBusExecutionException("No such interface: $interfaceName")
            return sniProperties()
        }
    }

    private fun menuItemProps(id: Int, propertyNames: List<String>): Map<String, Variant<*>> {
        val current = state
        val all: Map<String, Variant<*>> = when (id) {
            ID_ROOT -> linkedMapOf("children-display" to Variant("submenu"))
            ID_NOW_PLAYING -> {
                val label = buildString {
                    append(current.trackTitle ?: "Lucense")
                    if (!current.trackArtist.isNullOrBlank()) append(" — ").append(current.trackArtist)
                }
                linkedMapOf(
                    "label" to Variant(label),
                    "enabled" to Variant(false),
                    "visible" to Variant(!current.trackTitle.isNullOrBlank())
                )
            }
            ID_OPEN -> linkedMapOf(
                "label" to Variant("Open Lucense"),
                "enabled" to Variant(true),
                "visible" to Variant(true)
            )
            ID_MINI_PLAYER -> linkedMapOf(
                "label" to Variant("Mini player"),
                "toggle-type" to Variant("checkmark"),
                "toggle-state" to Variant(if (current.miniPlayer) 1 else 0),
                "enabled" to Variant(true),
                "visible" to Variant(true)
            )
            ID_SEP_1, ID_SEP_2 -> linkedMapOf(
                "type" to Variant("separator"),
                "visible" to Variant(true)
            )
            ID_PLAY_PAUSE -> linkedMapOf(
                "label" to Variant(if (current.playing) "Pause" else "Play"),
                "enabled" to Variant(true),
                "visible" to Variant(true)
            )
            ID_NEXT -> linkedMapOf(
                "label" to Variant("Next"),
                "enabled" to Variant(true),
                "visible" to Variant(true)
            )
            ID_PREVIOUS -> linkedMapOf(
                "label" to Variant("Previous"),
                "enabled" to Variant(true),
                "visible" to Variant(true)
            )
            ID_QUIT -> linkedMapOf(
                "label" to Variant("Quit Lucense"),
                "enabled" to Variant(true),
                "visible" to Variant(true)
            )
            else -> emptyMap()
        }
        if (propertyNames.isEmpty()) return all
        return all.filterKeys { it in propertyNames }
    }

    private fun allMenuIds(): List<Int> = buildList {
        if (!state.trackTitle.isNullOrBlank()) add(ID_NOW_PLAYING)
        add(ID_OPEN)
        add(ID_MINI_PLAYER)
        add(ID_SEP_1)
        add(ID_PLAY_PAUSE)
        add(ID_NEXT)
        add(ID_PREVIOUS)
        add(ID_SEP_2)
        add(ID_QUIT)
    }

    private fun buildMenuNode(id: Int, recursionDepth: Int, propertyNames: List<String>): MenuItem {
        val props = menuItemProps(id, propertyNames)
        if (id != ID_ROOT || recursionDepth == 0) {
            return MenuItem(id, props, emptyList())
        }
        val nextDepth = if (recursionDepth < 0) -1 else recursionDepth - 1
        val children = allMenuIds().map { childId ->
            Variant(buildMenuNode(childId, nextDepth, propertyNames), "(ia{sv}av)")
        }
        return MenuItem(id, props, children)
    }

    private fun handleMenuEvent(id: Int, eventId: String) {
        if (eventId != "clicked") return
        when (id) {
            ID_OPEN -> actions.onOpen()
            ID_MINI_PLAYER -> actions.onToggleMiniPlayer()
            ID_PLAY_PAUSE -> actions.onPlayPause()
            ID_NEXT -> actions.onNext()
            ID_PREVIOUS -> actions.onPrevious()
            ID_QUIT -> actions.onQuit()
        }
    }

    private inner class ExportedMenu : DBusMenu, Properties {
        override fun getObjectPath(): String = MENU_PATH

        override fun GetLayout(parentId: Int, recursionDepth: Int, propertyNames: List<String>): LayoutReply<UInt32, MenuItem> {
            return LayoutReply(UInt32(menuRevision.get().toLong()), buildMenuNode(parentId, recursionDepth, propertyNames))
        }

        override fun GetGroupProperties(ids: List<Int>, propertyNames: List<String>): List<GroupProperty> {
            return ids.map { id -> GroupProperty(id, menuItemProps(id, propertyNames)) }
        }

        override fun GetProperty(id: Int, name: String): Variant<*> {
            return menuItemProps(id, listOf(name))[name] ?: Variant("")
        }

        override fun Event(id: Int, eventId: String, data: Variant<*>, timestamp: UInt32) {
            handleMenuEvent(id, eventId)
        }

        override fun EventGroup(events: List<EventEntry>): List<Int> {
            val errors = mutableListOf<Int>()
            for (ev in events) {
                if (ev.id !in VALID_IDS) {
                    errors += ev.id
                } else {
                    handleMenuEvent(ev.id, ev.eventId)
                }
            }
            return errors
        }

        override fun AboutToShow(id: Int): Boolean = false

        override fun AboutToShowGroup(ids: List<Int>): AboutToShowGroupReply<List<Int>, List<Int>> =
            AboutToShowGroupReply(emptyList(), emptyList())

        private fun menuProperties(): Map<String, Variant<*>> = linkedMapOf(
            "Version" to Variant(UInt32(3)),
            "TextDirection" to Variant("ltr"),
            "Status" to Variant("normal"),
            "IconThemePath" to Variant(emptyList<String>(), "as")
        )

        @Suppress("UNCHECKED_CAST")
        override fun <A : Any?> Get(interfaceName: String, propertyName: String): A {
            if (interfaceName != MENU_IFACE) throw DBusExecutionException("No such interface: $interfaceName")
            return (menuProperties()[propertyName] ?: throw DBusExecutionException("No such property: $propertyName")) as A
        }

        override fun <A : Any?> Set(interfaceName: String, propertyName: String, value: A) = Unit

        override fun GetAll(interfaceName: String): Map<String, Variant<*>> {
            if (interfaceName != MENU_IFACE) throw DBusExecutionException("No such interface: $interfaceName")
            return menuProperties()
        }
    }

    companion object {
        const val KDE_WATCHER = "org.kde.StatusNotifierWatcher"
        const val FDO_WATCHER = "org.freedesktop.StatusNotifierWatcher"
        const val WATCHER_PATH = "/StatusNotifierWatcher"
        const val SNI_IFACE = "org.kde.StatusNotifierItem"
        const val SNI_PATH = "/StatusNotifierItem"
        const val MENU_IFACE = "com.canonical.dbusmenu"
        const val MENU_PATH = "/MenuBar"

        private const val ID_ROOT = 0
        private const val ID_NOW_PLAYING = 1
        private const val ID_OPEN = 2
        private const val ID_MINI_PLAYER = 3
        private const val ID_SEP_1 = 4
        private const val ID_PLAY_PAUSE = 5
        private const val ID_NEXT = 6
        private const val ID_PREVIOUS = 7
        private const val ID_SEP_2 = 8
        private const val ID_QUIT = 9
        private val VALID_IDS = setOf(
            ID_ROOT, ID_NOW_PLAYING, ID_OPEN, ID_MINI_PLAYER,
            ID_SEP_1, ID_PLAY_PAUSE, ID_NEXT, ID_PREVIOUS, ID_SEP_2, ID_QUIT
        )

        private val INSTANCE_SEQ = AtomicInteger(0)

        /** Checks whether a Freedesktop/KDE StatusNotifierWatcher is running on the session D-Bus. */
        fun isWatcherAvailable(connect: () -> DBusConnection = { Mpris.sessionBus() }): Boolean {
            if (!Platform.isLinux) return false
            return runCatching {
                val bus = connect()
                try {
                    val dbus = bus.getRemoteObject("org.freedesktop.DBus", "/org/freedesktop/DBus", DBus::class.java)
                    dbus.NameHasOwner(KDE_WATCHER) || dbus.NameHasOwner(FDO_WATCHER)
                } finally {
                    runCatching { bus.close() }
                }
            }.getOrDefault(false)
        }

        private val trayPixmaps: List<IconPixmap> by lazy {
            listOf(24, 32, 48, 64).mapNotNull { size ->
                runCatching {
                    val img = LinuxTray::class.java.getResourceAsStream("/icons/lucense-$size.png")?.use {
                        ImageIO.read(it)
                    } ?: return@mapNotNull null
                    toArgb32Pixmap(img)
                }.getOrNull()
            }
        }

        internal fun toArgb32Pixmap(image: BufferedImage): IconPixmap {
            val w = image.width
            val h = image.height
            val pixels = IntArray(w * h)
            image.getRGB(0, 0, w, h, pixels, 0, w)
            val bytes = ByteArray(pixels.size * 4)
            var out = 0
            for (argb in pixels) {
                bytes[out++] = ((argb ushr 24) and 0xFF).toByte()
                bytes[out++] = ((argb ushr 16) and 0xFF).toByte()
                bytes[out++] = ((argb ushr 8) and 0xFF).toByte()
                bytes[out++] = (argb and 0xFF).toByte()
            }
            return IconPixmap(w, h, bytes)
        }
    }
}
