package com.exo.musicplayer.desktop

import com.exo.musicplayer.data.net.Http
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.window.WindowPosition
import androidx.compose.runtime.CompositionLocalProvider
import com.exo.musicplayer.desktop.ui.LinuxFrame
import com.exo.musicplayer.desktop.ui.NativeFrame
import com.exo.musicplayer.desktop.ui.WindowEdges
import com.exo.musicplayer.desktop.ui.LocalBackdropMotion
import com.exo.musicplayer.desktop.ui.LocalWindowFrame
import com.exo.musicplayer.desktop.ui.WindowCorners
import com.exo.musicplayer.desktop.ui.WindowFrame
import com.exo.musicplayer.desktop.ui.rememberBackdropMotion
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.FrameWindowScope
import androidx.compose.ui.window.Tray
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import androidx.compose.ui.window.WindowPlacement
import com.exo.musicplayer.desktop.data.DesktopController
import com.exo.musicplayer.desktop.ui.DesktopApp
import com.exo.musicplayer.desktop.ui.LyricsWindow
import com.exo.musicplayer.desktop.ui.FullscreenLyrics
import com.exo.musicplayer.desktop.ui.TrimWindow
import com.exo.musicplayer.desktop.ui.MiniPlayer
import com.exo.musicplayer.desktop.ui.resolveMiniPlayerPosition
import com.exo.musicplayer.desktop.ui.SideButtonsHost
import com.exo.musicplayer.desktop.ui.Palette
import com.exo.musicplayer.desktop.ui.LucenseDesktopTheme
import com.exo.musicplayer.desktop.ui.LinuxDisplayScale
import com.exo.musicplayer.desktop.ui.LinuxScaledDensity
import com.exo.musicplayer.desktop.ui.ScaledToWindow
import com.exo.musicplayer.desktop.ui.WindowShortcuts
import com.exo.musicplayer.desktop.ui.shortcutActions
import com.exo.musicplayer.desktop.system.LinuxTray
import com.exo.musicplayer.desktop.system.SingleInstance
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import com.exo.musicplayer.desktop.ui.Motion
import com.exo.musicplayer.desktop.ui.WindowFade
import java.awt.GraphicsDevice
import java.awt.GraphicsEnvironment
import java.awt.Rectangle
import java.awt.SystemTray
import java.awt.Toolkit
import java.awt.image.BufferedImage
import javax.imageio.ImageIO
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.Dimension
import java.io.File
import javax.swing.JFileChooser
import javax.swing.UIManager
import javax.swing.filechooser.FileNameExtensionFilter
import com.exo.musicplayer.desktop.system.LogFile
import com.exo.musicplayer.desktop.data.AppDirs
import com.exo.musicplayer.desktop.ui.collectNowPlaying
import com.exo.musicplayer.desktop.system.Mpris
import com.exo.musicplayer.desktop.system.Platform
import com.exo.musicplayer.desktop.system.WindowsGraphicsGuard

/**
 * Windows entry point.
 *
 * The main window draws its own title strip, and hands moving, sizing and
 * snapping back to Windows ([NativeFrame]), so it keeps Windows' snap layouts,
 * animations and shadow.
 */
fun main(args: Array<String>) {
    if (Platform.isMac) {
        // Set before AWT/Swing initializes so macOS menu bar & Dock show "Lucense" and follow system appearance.
        System.setProperty("apple.awt.application.name", "Lucense")
        System.setProperty("apple.awt.application.appearance", "system")
    }
    // Before the first connection anywhere: the JDK reads its keep-alive pool size once.
    Http.keepConnections()
    // Already running - perhaps out of sight in the tray: that one takes the
    // files and comes to the front, and this one goes.
    if (SingleInstance.handOver(args)) return
    val gfxDecision = WindowsGraphicsGuard.prepare()
    nameTheWindowClass()
    // Before anything has anything to say: from here on it is kept in a file too.
    LogFile.install(File(AppDirs.root, "logs"), AppVersion.name)
    gfxDecision?.let { System.err.println("Lucense: Windows graphics renderer -> ${it.api} (${it.note})") }
    lucense(args)
    WindowsGraphicsGuard.markCleanExit()
    SingleInstance.stop()
    // Ensure lingering non-daemon library threads (e.g. dbus-java / AWT tray on Linux)
    // never keep a zombie JVM alive after the window closes and state is saved.
    kotlin.system.exitProcess(0)
}

/**
 * GNOME, KDE and the rest tie a window to its menu entry - for its icon in the dock
 * and in Alt+Tab, its name there, and whose notifications are whose - by the
 * window's X11 class. Java names that after the main class,
 * "com-exo-musicplayer-desktop-MainKt", which no menu entry is called, so Lucense
 * showed as that, with a blank icon. The package's entry is lucense-Lucense.desktop,
 * and a window class of the same name is matched to it. Needs
 * --add-opens java.desktop/sun.awt.X11 (build.gradle.kts adds it on Linux).
 */
private fun nameTheWindowClass() {
    if (!Platform.isLinux) return
    runCatching {
        val toolkit = java.awt.Toolkit.getDefaultToolkit()
        toolkit.javaClass.getDeclaredField("awtAppClassName").apply { isAccessible = true }.set(toolkit, Mpris.DESKTOP_ENTRY)
    }.onFailure { System.err.println("Lucense: the window keeps Java's class name (${it.message})") }
}

private fun lucense(args: Array<String>) = application {
    // Held here rather than inside AppHost so the controller outlives
    // recomposition and the window's key handler can reach it.
    val scope = rememberCoroutineScope()
    val controller = remember { DesktopController(scope) }

    // The main window's fade (made inside the window, where the AWT window is). Closing goes
    // through it, so the window fades before it hides or the app exits; without it (not made yet,
    // or the window is already in the tray) there is nothing to fade and it happens at once.
    var mainFade by remember { mutableStateOf<WindowFade?>(null) }
    val closeMain: () -> Unit = {
        val leave = {
            if (!controller.closeToTray()) {
                SingleInstance.stop()
                exitApplication()
            }
        }
        val fade = mainFade
        if (fade != null && controller.windowShown) fade.fadeOut(onDone = leave) else leave()
    }
    val quitMain: () -> Unit = {
        SingleInstance.stop()
        val fade = mainFade
        if (fade != null && controller.windowShown) fade.fadeOut(onDone = ::exitApplication) else exitApplication()
    }

    // The update helper is running and waits for this process to end before it
    // swaps the files: quit, the usual way (the library and settings are saved
    // as on any quit). Should something hold the JVM open, it is ended after 40
    // seconds, well inside the helper's 60-second wait.
    LaunchedEffect(controller.exitRequested) {
        if (!controller.exitRequested) return@LaunchedEffect
        Thread({
            Thread.sleep(40_000)
            Runtime.getRuntime().halt(0)
        }, "update-exit").apply { isDaemon = true }.start()
        quitMain()
    }

    // Build-time AppCDS training run: open the real window so Compose/Skiko/app classes
    // load, then exit cleanly so HotSpot flushes DumpLoadedClassList on Windows and Linux.
    if (System.getProperty("lucense.cds.training") == "true") {
        LaunchedEffect(Unit) {
            delay(5_000)
            exitApplication()
        }
    }

    // Lucense started again while this one runs: show this one, and play what it was opened with.
    remember {
        SingleInstance.listen { paths ->
            controller.showWindow()
            if (paths.isNotEmpty()) controller.openExternal(paths)
        }
        if (Platform.isMac) {
            installMacDesktopHandlers(
                onOpenFiles = { paths ->
                    controller.showWindow()
                    if (paths.isNotEmpty()) controller.openExternal(paths)
                },
                onReopen = { controller.showWindow() },
                onQuit = { quitMain() }
            )
        }
    }

    // A tray icon, so the keys and the transport are there while the window is
    // behind something else - or closed, when Lucense is kept in the tray.
    // On KDE Plasma / Wayland we use native StatusNotifierItem + DBusMenu instead
    // of AWT's XEmbed tray (which xembedsniproxy renders blurry or blank).
    var sniFailed by remember { mutableStateOf(false) }
    val awtTraySupported = remember { runCatching { SystemTray.isSupported() }.getOrDefault(false) }
    if (controller.linuxSniTrayAvailable && !sniFailed) {
        val playing by controller.engine.collectNowPlaying()
        val linuxTray = remember(controller) {
            LinuxTray(
                actions = object : LinuxTray.Actions {
                    override fun onOpen() { scope.launch { controller.showWindow() } }
                    override fun onToggleMiniPlayer() { scope.launch { controller.miniPlayer = !controller.miniPlayer } }
                    override fun onPlayPause() { scope.launch { controller.togglePlay() } }
                    override fun onNext() { scope.launch { controller.next() } }
                    override fun onPrevious() { scope.launch { controller.previous() } }
                    override fun onVolumeScroll(delta: Int) {
                        scope.launch {
                            val step = if (delta > 0) 0.05f else -0.05f
                            controller.volume = (controller.volume + step).coerceIn(0f, 1f)
                        }
                    }
                    override fun onQuit() { scope.launch { quitMain() } }
                }
            )
        }
        LaunchedEffect(linuxTray) {
            val started = withContext(Dispatchers.IO) { linuxTray.start() }
            if (!started) {
                sniFailed = true
                controller.markLinuxSniTrayFailed()
            }
        }
        DisposableEffect(linuxTray) {
            onDispose {
                val tray = linuxTray
                Thread({ tray.stop() }, "lucense-sni-stop").apply { isDaemon = true }.start()
            }
        }
        LaunchedEffect(playing.track, playing.playing, controller.miniPlayer) {
            val next = LinuxTray.State(
                trackTitle = playing.track?.title,
                trackArtist = playing.track?.displayArtist,
                playing = playing.playing,
                miniPlayer = controller.miniPlayer
            )
            withContext(Dispatchers.IO) { linuxTray.update(next) }
        }
    } else if (awtTraySupported) {
        val playing by controller.engine.collectNowPlaying()
        Tray(
            icon = remember { trayIcon() },
            tooltip = playing.track?.let { "${it.title} — Lucense" } ?: "Lucense",
            // A double-click on the icon, as Windows has it.
            onAction = { controller.showWindow() },
            menu = {
                Item("Open Lucense") { controller.showWindow() }
                CheckboxItem("Mini player", checked = controller.miniPlayer) { controller.miniPlayer = it }
                Separator()
                Item(if (playing.playing) "Pause" else "Play") { controller.togglePlay() }
                Item("Next") { controller.next() }
                Item("Previous") { controller.previous() }
                Separator()
                Item("Quit Lucense") { quitMain() }
            }
        )
    }

    // -Dlucense.window=900x600 starts at another size: for checking how a small window looks.
    val startSize = System.getProperty("lucense.window")?.split('x')?.mapNotNull { it.trim().toIntOrNull() }?.takeIf { it.size == 2 }
    // The main window itself, for the windows that belong to it (Trim).
    var mainAwt by remember { mutableStateOf<java.awt.Window?>(null) }
    // Match Windows' physical window size on fractionally-scaled Linux desktops.
    val windowExtra = LinuxDisplayScale.extra
    val mainWindow = rememberWindowState(
        width = ((startSize?.get(0) ?: 1280) * windowExtra).roundToInt().dp,
        height = ((startSize?.get(1) ?: 820) * windowExtra).roundToInt().dp
    )
    val shortcuts = remember(controller) { WindowShortcuts(controller.shortcutActions()) }
    // The other windows - the mini player, the lyrics - get the playing keys only.
    val playbackKeys = remember(controller) { WindowShortcuts(controller.shortcutActions(), playbackOnly = true) }
    Window(
        // Kept in the tray when that is chosen; otherwise closing quits.
        onCloseRequest = closeMain,
        visible = controller.windowShown,
        title = "Lucense",
        icon = painterResource(FALLBACK_ICON),
        state = mainWindow,
        // Lucense draws its own title strip and edges on Windows/Linux; on macOS a native
        // decorated window with fullWindowContent + transparentTitleBar gives authentic
        // traffic lights, native resizing, and native macOS fullscreen.
        undecorated = !Platform.isMac,
        // Window level, not view level: the keys have to work whether or not
        // the track table happens to hold focus. Which keys are taken before
        // the focus sees them, and which only after, is in WindowShortcuts.
        onPreviewKeyEvent = shortcuts::preview,
        onKeyEvent = shortcuts::bubble
    ) {
        EveryIconSize()
        LaunchedEffect(Unit) {
            mainAwt = window
            controller.attachWindow(window)
        }
        // Before Compose has painted anything the window shows its own background, which was
        // white (or black): the theme's base colour instead, so there is no flash. Done at once
        // and again once the window's inner parts exist.
        remember { paintBase(window) }
        LaunchedEffect(Unit) { paintBase(window) }
        // How this window fades. Whether the desktop can fade a whole window is found out once.
        val fadeScope = rememberCoroutineScope()
        val fade = remember { WindowFade({ window.opacity = it }, WindowFade.canFadeWindow(window), fadeScope) }
        DisposableEffect(fade) {
            mainFade = fade
            // Never leave the window part-way if this goes away mid-fade.
            onDispose { mainFade = null; fade.cancel() }
        }
        // Back from the tray: it was faded out to nothing, so fade it in.
        LaunchedEffect(controller.windowShown) { if (controller.windowShown) fade.fadeIn(restart = true) }
        // The smallest window the scaled layout still fits in.
        LaunchedEffect(Unit) { window.minimumSize = Dimension((760 * windowExtra).roundToInt(), (500 * windowExtra).roundToInt()) }
        // Asked to the front - from the tray, the mini player, MPRIS Raise, or a second start.
        LaunchedEffect(controller.windowRaised) {
            if (controller.windowRaised == 0) return@LaunchedEffect
            // A minimised window is still at full opacity, so it starts over; one that was
            // mid-fade-out (closed, then opened again) turns round from where it is.
            fade.fadeIn(restart = true)
            mainWindow.isMinimized = false
            window.toFront()
            window.requestFocus()
            if (Platform.isLinux) {
                repeat(5) { attempt ->
                    if (LinuxFrame.activateWindow(window)) return@LaunchedEffect
                    delay(35L * (attempt + 1))
                }
            }
        }
        // Anything Windows handed over: a double-clicked file, or "Open with".
        LaunchedEffect(Unit) { controller.openExternal(args.toList()) }
        // The title strip's close button, like the window's: into the tray when that is chosen.
        val frame = remember { WindowFrame(window) { closeMain() } }
        LaunchedEffect(Unit) {
            if (Platform.isMac) {
                window.rootPane.putClientProperty("apple.awt.fullWindowContent", true)
                window.rootPane.putClientProperty("apple.awt.transparentTitleBar", true)
                window.rootPane.putClientProperty("apple.awt.windowTitleVisible", false)
            } else if (Platform.isWindows) {
                // Defer Windows WndProc subclassing until the window is displayable with non-zero bounds
                // so SWP_FRAMECHANGED does not trigger a resize race during Skiko's initial surface setup.
                for (attempt in 0 until 20) {
                    if (window.isDisplayable && window.width > 0 && window.height > 0) break
                    delay(15L)
                }
                javax.swing.SwingUtilities.invokeLater {
                    if (NativeFrame.install(window, frame)) {
                        window.undecoratedResizerThickness = 0.dp
                    }
                    WindowCorners.round(window)
                }
            } else {
                // On Linux, the window manager moves, sizes and snaps it from here on;
                // Compose's own resize border along the edges would only be in the way.
                if (LinuxFrame.install(window, frame)) {
                    window.undecoratedResizerThickness = 0.dp
                }
            }
        }
        // The mouse's side buttons, over the whole window: see MouseButtons.kt.
        SideButtonsHost(window, shortcuts) {
        val motion = rememberBackdropMotion(window, controller.unfocusedBackdrop)
        CompositionLocalProvider(
            LocalWindowFrame provides frame,
            LocalBackdropMotion provides motion
        ) {
            LucenseDesktopTheme {
                // Drawn, not laid out: when the window can't be faded as a whole, the picture is.
                Box(Modifier.fillMaxSize().graphicsLayer { alpha = fade.contentAlpha }) {
                    // The layout adapts down to 820x500 without fractional scaling, preserving crisp
                    // 1:1 text and hairline rendering at 1080p half-screen or tiled window sizes; only
                    // below that is it drawn smaller, and never under 80 %.
                    ScaledToWindow(designWidth = MAIN_DESIGN_WIDTH, designHeight = MAIN_DESIGN_HEIGHT, minScale = 0.8f) {
                        AppHost(controller)
                    }
                    // Over everything, but only along the window's edges.
                    WindowEdges(frame)
                }
            }
        }
        }
    }

    if (controller.miniPlayer) {
        val miniWidthDp = (392 * windowExtra).roundToInt()
        val miniHeightDp = (128 * windowExtra).roundToInt()
        val miniTransparent = !Platform.isLinux
        val initialMiniPosition = remember(mainAwt, miniWidthDp, miniHeightDp) {
            val env = GraphicsEnvironment.getLocalGraphicsEnvironment()
            val screens = env.screenDevices.map { it.defaultConfiguration.bounds }
            val cfg = mainAwt?.takeIf { it.isShowing }?.graphicsConfiguration
                ?: env.defaultScreenDevice.defaultConfiguration
            val b = cfg.bounds
            val insets = runCatching { Toolkit.getDefaultToolkit().getScreenInsets(cfg) }
                .getOrDefault(java.awt.Insets(0, 0, 0, 0))
            val working = Rectangle(
                b.x + insets.left,
                b.y + insets.top,
                (b.width - insets.left - insets.right).coerceAtLeast(miniWidthDp),
                (b.height - insets.top - insets.bottom).coerceAtLeast(miniHeightDp)
            )
            resolveMiniPlayerPosition(
                saved = controller.settings.miniPlayerAt,
                widthDp = miniWidthDp,
                heightDp = miniHeightDp,
                screens = screens,
                workingArea = working
            )
        }
        val miniState = rememberWindowState(
            width = miniWidthDp.dp,
            height = miniHeightDp.dp,
            position = initialMiniPosition
        )
        Window(
            onCloseRequest = { controller.miniPlayer = false },
            title = "Mini Player · Lucense",
            icon = painterResource(FALLBACK_ICON),
            state = miniState,
            undecorated = true,
            transparent = miniTransparent,
            resizable = false,
            alwaysOnTop = true,
            onPreviewKeyEvent = playbackKeys::preview,
            onKeyEvent = playbackKeys::bubble
        ) {
            EveryIconSize()
            remember { paintBase(window) }
            LaunchedEffect(Unit) { paintBase(window) }
            if (Platform.isLinux) {
                LaunchedEffect(Unit) {
                    for (attempt in 0 until 12) {
                        if (LinuxFrame.configureMiniPlayer(window) && LinuxFrame.isMiniPlayerAbove(window)) break
                        delay(if (attempt < 4) 35L else 80L)
                    }
                    window.isAlwaysOnTop = true
                    LinuxFrame.activateWindow(window)
                    javax.swing.SwingUtilities.invokeLater {
                        window.toFront()
                        window.validate()
                        window.repaint()
                    }
                }
            }
            LaunchedEffect(Unit) {
                var initialEmission = true
                snapshotFlow { miniState.position }.collectLatest { at ->
                    if (initialEmission) {
                        initialEmission = false
                        return@collectLatest
                    }
                    if (at is WindowPosition.Absolute) {
                        if (at.x.value == 0f && at.y.value == 0f) return@collectLatest
                        delay(300)
                        controller.settings.miniPlayerAt = "${at.x.value},${at.y.value}"
                    }
                }
            }
            SideButtonsHost(window, playbackKeys) {
            LinuxScaledDensity {
            LucenseDesktopTheme {
                MiniPlayer(
                    controller,
                    onExpand = { controller.showWindow() },
                    onClose = { controller.miniPlayer = false },
                    transparentWindow = miniTransparent
                )
            }
            }
            }
        }
    }

    controller.trimming?.let { track ->
        // Owned by the main window, so it stays in front of it; another song's Trim is a new window.
        key(track.file) { TrimWindow(controller, track, mainAwt) { controller.trimming = null } }
    }

    if (controller.lyricsFullscreen) {
        val screen = remember { targetScreenFor(mainAwt) }
        val spec = remember(screen) {
            fullscreenWindowSpec(Platform.isLinux, LinuxFrame.fullscreenSupported, screen)
        }
        Window(
            onCloseRequest = { controller.lyricsFullscreen = false },
            title = "Lyrics · Lucense",
            icon = painterResource(FALLBACK_ICON),
            state = rememberWindowState(
                placement = WindowPlacement.Floating,
                position = spec.position,
                size = spec.size
            ),
            undecorated = true,
            resizable = true,
            alwaysOnTop = spec.alwaysOnTop,
            onPreviewKeyEvent = { event ->
                if (event.type == KeyEventType.KeyDown && event.key == Key.Escape) {
                    controller.lyricsFullscreen = false
                    true
                } else {
                    playbackKeys.preview(event)
                }
            },
            onKeyEvent = playbackKeys::bubble
        ) {
            EveryIconSize()
            remember { paintBase(window) }
            LaunchedEffect(Unit) { paintBase(window) }
            if (Platform.isLinux) {
                LaunchedEffect(Unit) {
                    if (spec.useLinuxEwmh) {
                        for (attempt in 0 until 12) {
                            if (LinuxFrame.isFullscreen(window)) break
                            LinuxFrame.setFullscreen(window, true)
                            delay(if (attempt < 4) 35L else 80L)
                        }
                        if (!LinuxFrame.isFullscreen(window)) {
                            window.bounds = screen
                            window.isAlwaysOnTop = true
                        }
                    }
                    window.toFront()
                    window.requestFocus()
                }
            }
            SideButtonsHost(window, playbackKeys) { LinuxScaledDensity { LucenseDesktopTheme { FullscreenLyrics(controller) } } }
        }
    }

    if (controller.lyricsDetached) {
        Window(
            onCloseRequest = { controller.lyricsDetached = false },
            title = "Lyrics · Lucense",
            icon = painterResource(FALLBACK_ICON),
            state = rememberWindowState(
                width = (460 * windowExtra).roundToInt().dp,
                height = (700 * windowExtra).roundToInt().dp
            ),
            onPreviewKeyEvent = playbackKeys::preview,
            onKeyEvent = playbackKeys::bubble
        ) {
            EveryIconSize()
            LaunchedEffect(Unit) { window.minimumSize = Dimension((300 * windowExtra).roundToInt(), (360 * windowExtra).roundToInt()) }
            SideButtonsHost(window, playbackKeys) {
            LucenseDesktopTheme {
                ScaledToWindow(designWidth = 420.dp, designHeight = 560.dp) { LyricsWindow(controller) }
            }
            }
        }
    }
}

internal val MAIN_DESIGN_WIDTH = 820.dp
internal val MAIN_DESIGN_HEIGHT = 500.dp

/**
 * The sizes the icon is drawn at, the same set as the installer's .ico. Below
 * 128 pixels they show the cat alone, because the wordmark can't be read that
 * small.
 */
private val ICON_SIZES = listOf(16, 20, 24, 32, 40, 48, 64, 128, 256)

/** What a window shows for the moment before [EveryIconSize] takes over. */
private const val FALLBACK_ICON = "icons/lucense-128.png"

/**
 * Orders window icon variants for the host platform.
 *
 * On Linux X11/XWayland, OpenJDK writes `_NET_WM_ICON` in list order and clamps
 * entries larger than 128 px down to 128x128; placing the largest ≤128 px icon
 * first prevents docks or window managers that read only the first entry from
 * grabbing the blurry 16x16 icon.
 */
internal fun windowIconsForPlatform(icons: List<BufferedImage>, isLinux: Boolean): List<BufferedImage> {
    if (!isLinux || icons.isEmpty()) return icons
    val x11Fit = icons.filter { it.width <= 128 && it.height <= 128 }.ifEmpty { icons }
    return x11Fit.sortedByDescending { maxOf(it.width, it.height) }
}

private fun loadIconSize(size: Int): BufferedImage? =
    Thread.currentThread().contextClassLoader
        ?.getResourceAsStream("icons/lucense-$size.png")
        ?.use { ImageIO.read(it) }

private val iconImages: List<BufferedImage> by lazy {
    ICON_SIZES.mapNotNull(::loadIconSize)
}

/**
 * Hands the window its icon at every size, so Windows picks one instead of
 * shrinking a single picture itself. Loaded on IO so startup never blocks
 * waiting on nine PNG decodes before the first frame paints.
 *
 * Windows does that shrink in one step, and it is where the speckle came from.
 * Measured against a clean box-filtered shrink, one step is 13 levels out at
 * 16 pixels; these images, halved down to size, are under one level out.
 */
@Composable
private fun FrameWindowScope.EveryIconSize() {
    LaunchedEffect(Unit) {
        val loaded = withContext(Dispatchers.IO) { iconImages }
        val resolved = windowIconsForPlatform(loaded, Platform.isLinux)
        if (resolved.isNotEmpty()) window.iconImages = resolved
    }
}

/** The tray's picture, at the size the tray shows it on this screen; decodes only that single size. */
private fun trayIcon(): Painter {
    val scale = runCatching {
        GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice
            .defaultConfiguration.defaultTransform.scaleX
    }.getOrDefault(1.0)
    val wanted = ceil(SystemTray.getSystemTray().trayIconSize.width * scale).toInt()
    val size = ICON_SIZES.firstOrNull { it >= wanted } ?: ICON_SIZES.last()
    val image = loadIconSize(size) ?: iconImages.last()
    return BitmapPainter(image.toComposeImageBitmap())
}

@Composable
private fun AppHost(controller: DesktopController) {
    val status by controller.engine.collectNowPlaying()

    // Shown once per launch, not on every navigation — a splash that reappears
    // when you switch tabs is an interruption, not an introduction.
    var booting by remember { mutableStateOf(true) }

    DisposableEffect(Unit) {
        controller.start()
        onDispose { controller.release() }
    }

    // The start-up screen leaves once the interface has really drawn a frame (not at a fixed
    // time from the start, which a slow first frame used up), and then it fades rather than goes.
    LaunchedEffect(Unit) {
        withFrameNanos { }
        withFrameNanos { }
        delay(Motion.BOOT_HOLD_MS)
        booting = false
    }
    val bootAlpha by animateFloatAsState(if (booting) 1f else 0f, Motion.firstFrame())

    // Roll on to the next track when one runs out. The engine says when that
    // happened; working it out from the position meant that pausing a track
    // whose length was unknown counted as finishing it, and skipped ahead.
    LaunchedEffect(status.ended, status.track) {
        if (status.ended) controller.advance()
    }

    Box(Modifier.fillMaxSize()) {
        DesktopApp(
            controller,
            onChooseFolder = ::chooseFolder,
            onChooseMedia = ::chooseMediaFile,
            onPickPlaylistFile = ::choosePlaylistFile,
            onChooseBackupFile = ::chooseBackupFile,
            onChooseTrackFile = ::chooseAudioTrackFile
        )
        // The interface is complete underneath, so fading this out is the interface fading in.
        if (bootAlpha > 0f) BootScreen(Modifier.graphicsLayer { alpha = bootAlpha })
    }
}

/**
 * The window's own background, in the theme's base colour, on it and everything inside it.
 * Before the first frame that is all there is to see - and the default is white.
 */
private fun paintBase(window: java.awt.Window) {
    val base = java.awt.Color(Palette.Base.toArgb() or 0xFF000000.toInt(), false)
    fun paint(part: java.awt.Component) {
        runCatching { part.background = base }
        (part as? java.awt.Container)?.components?.forEach { paint(it) }
    }
    paint(window)
}

@Composable
private fun BootScreen(modifier: Modifier = Modifier) {
    var visible by remember { mutableStateOf(false) }
    val alpha by animateFloatAsState(if (visible) 1f else 0f, tween(500))
    LaunchedEffect(Unit) { visible = true }

    Box(
        modifier.fillMaxSize().background(Palette.Base),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.alpha(alpha)
        ) {
            Box(Modifier.size(14.dp).clip(CircleShape).background(Palette.Accent))
            Spacer(Modifier.height(20.dp))
            Text(
                "Lucense",
                style = MaterialTheme.typography.headlineMedium,
                color = Palette.Text
            )
        }
    }
}

/**
 * Applies the OS Swing look and feel lazily when the first file chooser opens,
 * avoiding synchronous Swing/UxTheme classloading on the startup path.
 */
private val systemLookAndFeel by lazy {
    runCatching { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()) }
}

/**
 * File picker for identification.
 *
 * Deliberately unfiltered beyond a convenience filter: the fingerprinter takes
 * whatever ffmpeg can open, and a hard whitelist would refuse files that would
 * in fact have worked.
 */
private fun installMacDesktopHandlers(
    onOpenFiles: (List<String>) -> Unit,
    onReopen: () -> Unit,
    onQuit: () -> Unit
) {
    runCatching {
        if (!java.awt.Desktop.isDesktopSupported()) return
        val desktop = java.awt.Desktop.getDesktop()
        if (desktop.isSupported(java.awt.Desktop.Action.APP_OPEN_FILE)) {
            desktop.setOpenFileHandler { event ->
                val paths = event.files.orEmpty().map { it.absolutePath }
                javax.swing.SwingUtilities.invokeLater { onOpenFiles(paths) }
            }
        }
        if (desktop.isSupported(java.awt.Desktop.Action.APP_QUIT_HANDLER)) {
            desktop.setQuitHandler { _, response ->
                // Cancel AWT's abrupt termination so Lucense runs its full clean shutdown.
                response.cancelQuit()
                javax.swing.SwingUtilities.invokeLater { onQuit() }
            }
        }
        desktop.addAppEventListener(object : java.awt.desktop.AppReopenedListener {
            override fun appReopened(e: java.awt.desktop.AppReopenedEvent) {
                javax.swing.SwingUtilities.invokeLater { onReopen() }
            }
        })
    }
}

private sealed interface LinuxDialogResult {
    data class Selected(val file: File) : LinuxDialogResult
    data object Cancelled : LinuxDialogResult
    data object Unavailable : LinuxDialogResult
}

private fun runLinuxNativeFileDialog(
    title: String,
    directory: Boolean = false,
    save: Boolean = false,
    suggestedName: String? = null,
    kdialogFilter: String? = null,
    zenityFilter: String? = null
): LinuxDialogResult {
    if (!Platform.isLinux) return LinuxDialogResult.Unavailable
    val startDir = System.getProperty("user.home").orEmpty().ifBlank { "/" }
    val initialPath = if (suggestedName.isNullOrBlank()) startDir else File(startDir, suggestedName).absolutePath

    Platform.onPath("kdialog")?.let { kdialog ->
        val cmd = buildList {
            add(kdialog.absolutePath)
            add("--title"); add(title)
            when {
                directory -> {
                    add("--getexistingdirectory"); add(startDir)
                }
                save -> {
                    add("--getsavefilename"); add(initialPath)
                    kdialogFilter?.let { add(it) }
                }
                else -> {
                    add("--getopenfilename"); add(startDir)
                    kdialogFilter?.let { add(it) }
                }
            }
        }
        val res = runNativeDialogProcess(cmd)
        if (res != LinuxDialogResult.Unavailable) return res
    }

    Platform.onPath("zenity")?.let { zenity ->
        val cmd = buildList {
            add(zenity.absolutePath)
            add("--file-selection")
            add("--title=$title")
            if (directory) add("--directory")
            if (save) {
                add("--save"); add("--confirm-overwrite")
                if (!suggestedName.isNullOrBlank()) add("--filename=$initialPath")
            }
            zenityFilter?.let { add("--file-filter=$it") }
        }
        val res = runNativeDialogProcess(cmd)
        if (res != LinuxDialogResult.Unavailable) return res
    }

    return LinuxDialogResult.Unavailable
}

private fun runNativeDialogProcess(command: List<String>): LinuxDialogResult = runCatching {
    val process = ProcessBuilder(command)
        .redirectError(ProcessBuilder.Redirect.DISCARD)
        .start()
    val output = process.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }.trim()
    val code = process.waitFor()
    when {
        code == 0 && output.isNotBlank() -> LinuxDialogResult.Selected(File(output))
        code == 1 || (code == 0 && output.isBlank()) -> LinuxDialogResult.Cancelled
        else -> LinuxDialogResult.Unavailable
    }
}.getOrDefault(LinuxDialogResult.Unavailable)

private fun chooseMediaFile(): File? {
    if (Platform.isLinux) {
        when (val res = runLinuxNativeFileDialog(
            title = "Choose audio or video to identify",
            kdialogFilter = "*.mp3 *.flac *.wav *.ogg *.opus *.m4a *.aac *.wma *.aiff *.alac *.mp4 *.mkv *.webm *.mov *.avi *.m4v *.3gp *.flv *.wmv *.mpg *.mpeg|Audio and video (*.*)",
            zenityFilter = "Audio and video | *.mp3 *.flac *.wav *.ogg *.opus *.m4a *.aac *.wma *.aiff *.alac *.mp4 *.mkv *.webm *.mov *.avi"
        )) {
            is LinuxDialogResult.Selected -> return res.file
            LinuxDialogResult.Cancelled -> return null
            LinuxDialogResult.Unavailable -> Unit
        }
    }
    if (Platform.isMac) {
        val dialog = java.awt.FileDialog(null as java.awt.Frame?, "Choose audio or video to identify", java.awt.FileDialog.LOAD)
        dialog.isVisible = true
        val dir = dialog.directory ?: return null
        val file = dialog.file ?: return null
        return File(dir, file)
    }
    systemLookAndFeel
    val chooser = JFileChooser().apply {
        dialogTitle = "Choose audio or video to identify"
        fileSelectionMode = JFileChooser.FILES_ONLY
        isAcceptAllFileFilterUsed = true
        fileFilter = FileNameExtensionFilter(
            "Audio and video",
            "mp3", "flac", "wav", "ogg", "opus", "m4a", "aac", "wma", "aiff", "alac",
            "mp4", "mkv", "webm", "mov", "avi", "m4v", "3gp", "flv", "wmv", "mpg", "mpeg"
        )
    }
    return if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
        chooser.selectedFile
    } else {
        null
    }
}

private fun chooseBackupFile(): File? {
    if (Platform.isLinux) {
        when (val res = runLinuxNativeFileDialog(
            title = "Import Lucense backup",
            kdialogFilter = "*.zip *.txt|Lucense backups (*.zip *.txt)",
            zenityFilter = "Lucense backups | *.zip *.txt"
        )) {
            is LinuxDialogResult.Selected -> return res.file
            LinuxDialogResult.Cancelled -> return null
            LinuxDialogResult.Unavailable -> Unit
        }
    }
    if (Platform.isMac) {
        val dialog = java.awt.FileDialog(null as java.awt.Frame?, "Import Lucense backup", java.awt.FileDialog.LOAD)
        dialog.isVisible = true
        val dir = dialog.directory ?: return null
        val file = dialog.file ?: return null
        return File(dir, file)
    }
    systemLookAndFeel
    val chooser = JFileChooser().apply {
        dialogTitle = "Import Lucense backup"
        fileSelectionMode = JFileChooser.FILES_ONLY
        fileFilter = FileNameExtensionFilter("Lucense backup (*.zip, *.txt)", "zip", "txt")
    }
    return if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
        chooser.selectedFile
    } else {
        null
    }
}

private fun chooseAudioTrackFile(suggestedName: String): File? {
    val title = if (suggestedName.isBlank()) "Locate audio file" else "Locate file for \"$suggestedName\""
    if (Platform.isLinux) {
        when (val res = runLinuxNativeFileDialog(
            title = title,
            kdialogFilter = "*.mp3 *.flac *.wav *.ogg *.opus *.m4a *.aac *.wma *.aiff *.alac *.wv *.ape|Audio files",
            zenityFilter = "Audio files | *.mp3 *.flac *.wav *.ogg *.opus *.m4a *.aac *.wma *.aiff *.alac *.wv *.ape"
        )) {
            is LinuxDialogResult.Selected -> return res.file
            LinuxDialogResult.Cancelled -> return null
            LinuxDialogResult.Unavailable -> Unit
        }
    }
    if (Platform.isMac) {
        val dialog = java.awt.FileDialog(null as java.awt.Frame?, title, java.awt.FileDialog.LOAD)
        dialog.isVisible = true
        val dir = dialog.directory ?: return null
        val file = dialog.file ?: return null
        return File(dir, file)
    }
    systemLookAndFeel
    val chooser = JFileChooser().apply {
        dialogTitle = title
        fileSelectionMode = JFileChooser.FILES_ONLY
        isAcceptAllFileFilterUsed = true
        fileFilter = FileNameExtensionFilter(
            "Audio files",
            "mp3", "flac", "wav", "ogg", "opus", "m4a", "aac", "wma", "aiff", "alac", "wv", "ape"
        )
    }
    return if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
        chooser.selectedFile
    } else {
        null
    }
}

/**
 * Open/save picker for shared playlists.
 *
 * Defaults to .txt because the whole point is a file that can be emailed or
 * pasted into a chat without anyone wondering what it is.
 */
private fun choosePlaylistFile(save: Boolean, suggested: String): File? {
    val cleanSuggested = suggested.takeIf { it.isNotBlank() }?.let {
        it.replace(Regex("""[\/:*?"<>|]"""), "_") + ".txt"
    }
    if (Platform.isLinux) {
        when (val res = runLinuxNativeFileDialog(
            title = if (save) "Export playlist" else "Import a playlist",
            save = save,
            suggestedName = if (save) cleanSuggested else null,
            kdialogFilter = "*.txt *.m3u *.csv|Playlist files (*.txt *.m3u *.csv)",
            zenityFilter = "Playlist files | *.txt *.m3u *.csv"
        )) {
            is LinuxDialogResult.Selected -> {
                val chosen = res.file
                return if (save && chosen.extension.isBlank()) File(chosen.absolutePath + ".txt") else chosen
            }
            LinuxDialogResult.Cancelled -> return null
            LinuxDialogResult.Unavailable -> Unit
        }
    }
    if (Platform.isMac) {
        val mode = if (save) java.awt.FileDialog.SAVE else java.awt.FileDialog.LOAD
        val dialog = java.awt.FileDialog(
            null as java.awt.Frame?,
            if (save) "Export playlist" else "Import a playlist",
            mode
        )
        if (cleanSuggested != null && save) {
            dialog.file = cleanSuggested
        }
        dialog.isVisible = true
        val dir = dialog.directory ?: return null
        val file = dialog.file ?: return null
        val chosen = File(dir, file)
        return if (save && chosen.extension.isBlank()) File(chosen.absolutePath + ".txt") else chosen
    }
    systemLookAndFeel
    val chooser = JFileChooser().apply {
        dialogTitle = if (save) "Export playlist" else "Import a playlist"
        fileSelectionMode = JFileChooser.FILES_ONLY
        fileFilter = FileNameExtensionFilter("Playlist text file", "txt", "m3u", "csv")
        if (cleanSuggested != null && save) {
            selectedFile = File(cleanSuggested)
        }
    }
    val approved = if (save) {
        chooser.showSaveDialog(null)
    } else {
        chooser.showOpenDialog(null)
    } == JFileChooser.APPROVE_OPTION
    if (!approved) return null

    val chosen = chooser.selectedFile ?: return null
    return if (save && chosen.extension.isBlank()) File(chosen.absolutePath + ".txt") else chosen
}

private fun chooseFolder(): File? {
    if (Platform.isLinux) {
        when (val res = runLinuxNativeFileDialog(
            title = "Choose a folder",
            directory = true
        )) {
            is LinuxDialogResult.Selected -> return res.file.takeIf { it.isDirectory }
            LinuxDialogResult.Cancelled -> return null
            LinuxDialogResult.Unavailable -> Unit
        }
    }
    if (Platform.isMac) {
        val prev = System.getProperty("apple.awt.fileDialogForDirectories")
        try {
            System.setProperty("apple.awt.fileDialogForDirectories", "true")
            val dialog = java.awt.FileDialog(null as java.awt.Frame?, "Choose a folder", java.awt.FileDialog.LOAD)
            dialog.isVisible = true
            val dir = dialog.directory ?: return null
            val file = dialog.file ?: return null
            return File(dir, file).takeIf { it.isDirectory }
        } finally {
            if (prev == null) System.clearProperty("apple.awt.fileDialogForDirectories")
            else System.setProperty("apple.awt.fileDialogForDirectories", prev)
        }
    }
    systemLookAndFeel
    val chooser = JFileChooser().apply {
        fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
        dialogTitle = "Choose a folder"
    }
    return if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
        chooser.selectedFile
    } else {
        null
    }
}

internal data class FullscreenWindowSpec(
    val position: WindowPosition,
    val size: DpSize,
    val alwaysOnTop: Boolean,
    val useLinuxEwmh: Boolean
)

/**
 * Chooses initial window geometry and stacking for Fullscreen Lyrics.
 *
 * On Linux desktops whose compositor supports EWMH `_NET_WM_STATE_FULLSCREEN`
 * (COSMIC, GNOME, KDE, Sway/XWayland), starting a `Floating` window already at
 * full display size causes compositors to clamp/offset it below top panels
 * and ignore client-set `(x, y)` coordinates. Starting centered at 2/3 size
 * without `alwaysOnTop` lets `_NET_WM_STATE_FULLSCREEN` cleanly promote the
 * window across the full monitor above panels.
 */
internal fun fullscreenWindowSpec(
    isLinux: Boolean,
    ewmhFullscreen: Boolean,
    screen: java.awt.Rectangle
): FullscreenWindowSpec = if (isLinux && ewmhFullscreen) {
    FullscreenWindowSpec(
        position = WindowPosition(Alignment.Center),
        size = DpSize(
            (screen.width * 2 / 3).coerceAtLeast(800).dp,
            (screen.height * 2 / 3).coerceAtLeast(500).dp
        ),
        alwaysOnTop = false,
        useLinuxEwmh = true
    )
} else {
    FullscreenWindowSpec(
        position = WindowPosition(screen.x.dp, screen.y.dp),
        size = DpSize(screen.width.dp, screen.height.dp),
        alwaysOnTop = true,
        useLinuxEwmh = false
    )
}

/** Prefers the monitor hosting [owner], falling back to the pointer monitor. */
private fun targetScreenFor(owner: java.awt.Window?): java.awt.Rectangle =
    owner?.takeIf { it.isShowing }?.graphicsConfiguration?.bounds ?: screenUnderPointer()

/** The bounds of the screen the pointer is on: where the button for fullscreen lyrics was pressed. */
private fun screenUnderPointer(): java.awt.Rectangle {
    val at = java.awt.MouseInfo.getPointerInfo()?.location
    val screens = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.map { it.defaultConfiguration.bounds }
    return screens.firstOrNull { at != null && it.contains(at) } ?: screens.first()
}
