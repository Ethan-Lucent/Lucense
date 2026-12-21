package com.exo.musicplayer.desktop.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isTertiaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.exo.musicplayer.desktop.system.Platform
import com.exo.musicplayer.desktop.system.SandboxShare
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Component
import java.awt.Cursor
import java.awt.Font
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.GraphicsDevice
import java.awt.GraphicsEnvironment
import java.awt.KeyboardFocusManager
import java.awt.MouseInfo
import java.awt.Point
import java.awt.Rectangle
import java.awt.RenderingHints
import java.awt.Toolkit
import java.awt.Window
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.Transferable
import java.awt.datatransfer.UnsupportedFlavorException
import java.awt.dnd.DnDConstants
import java.awt.dnd.DragGestureEvent
import java.awt.dnd.DragGestureRecognizer
import java.awt.dnd.DragSource
import java.awt.dnd.DragSourceAdapter
import java.awt.dnd.DragSourceDragEvent
import java.awt.dnd.DragSourceDropEvent
import java.awt.dnd.DragSourceEvent
import java.awt.dnd.DragSourceMotionListener
import java.awt.event.InputEvent
import java.awt.event.MouseEvent
import java.awt.geom.AffineTransform
import java.awt.geom.Ellipse2D
import java.awt.geom.Path2D
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import java.io.File
import javax.swing.JPanel
import javax.swing.JWindow
import javax.swing.SwingUtilities
import javax.swing.Timer

private const val DRAG_GHOST_WINDOW_NAME = "lucense-drag-ghost"

/**
 * Songs dragged out of Lucense as their files: onto the desktop or into a
 * folder, a chat, an editor. Always a copy - the library's own files never
 * move because of a drag.
 *
 * Started through AWT rather than Compose's dragAndDropSource: Compose 1.7.3
 * always asks Swing for a *move*, and Swing quietly drops a drag whose source
 * offers only a copy - so nothing happened at all. Offering a move as well
 * would let Explorer/Nautilus move the song out of the music folder.
 */
object DragOut {
    /** While one of Lucense's own drags is under way, so the window doesn't take it back as an import. */
    @Volatile
    var active: Boolean = false

    /** Starts the OS drag; replaced in a test, which can't let one start on a live desktop. */
    internal var start: (DragGestureEvent, Transferable) -> Unit = { gesture, files ->
        val rawFiles = (files as? FileList)?.files.orEmpty()
        val label = dragLabelFor(rawFiles)
        val accentArgb = runCatching { Palette.Accent.toArgb() }.getOrDefault(0xFFB078FF.toInt())
        val surfaceArgb = runCatching { Palette.Raised.toArgb() }.getOrDefault(0xFF1A1A22.toInt())
        val textArgb = runCatching { Palette.Text.toArgb() }.getOrDefault(0xFFF5F5F5.toInt())
        val owner = (gesture.component as? Window) ?: SwingUtilities.getWindowAncestor(gesture.component)
        val initialScreen = MouseInfo.getPointerInfo()?.location
            ?: Point(gesture.dragOrigin).also {
                runCatching { SwingUtilities.convertPointToScreen(it, gesture.component) }
            }

        val nativeImageSupported = DragSource.isDragImageSupported()
        val overlay = if (!nativeImageSupported && !GraphicsEnvironment.isHeadless()) {
            runCatching {
                DragGhostOverlay(
                    owner = owner,
                    label = label,
                    accentArgb = accentArgb,
                    surfaceArgb = surfaceArgb,
                    textArgb = textArgb
                ).also { it.showAt(initialScreen) }
            }.getOrNull()
        } else {
            null
        }

        val copyCursor = linuxDragCursor(dropAllowed = true, accentArgb = accentArgb) ?: DragSource.DefaultCopyDrop
        val noDropCursor = linuxDragCursor(dropAllowed = false, accentArgb = accentArgb) ?: DragSource.DefaultCopyNoDrop
        var lastDropAllowed: Boolean? = true

        fun applyDropState(dsde: DragSourceDragEvent) {
            val allowed = dsde.dropAction != DnDConstants.ACTION_NONE
            if (allowed != lastDropAllowed) {
                lastDropAllowed = allowed
                dsde.dragSourceContext.cursor = if (allowed) copyCursor else noDropCursor
                overlay?.setDropAllowed(allowed)
            }
        }

        val listener = object : DragSourceAdapter() {
            override fun dragEnter(dsde: DragSourceDragEvent) = applyDropState(dsde)
            override fun dragOver(dsde: DragSourceDragEvent) = applyDropState(dsde)
            override fun dropActionChanged(dsde: DragSourceDragEvent) = applyDropState(dsde)

            override fun dragExit(dse: DragSourceEvent) {
                if (lastDropAllowed != false) {
                    lastDropAllowed = false
                    dse.dragSourceContext.cursor = noDropCursor
                    overlay?.setDropAllowed(false)
                }
            }

            override fun dragDropEnd(event: DragSourceDropEvent) {
                active = false
                overlay?.close()
            }
        }

        try {
            val dragImage = if (nativeImageSupported) {
                renderDragBadge(
                    label = label,
                    accentArgb = accentArgb,
                    surfaceArgb = surfaceArgb,
                    textArgb = textArgb,
                    dropAllowed = true
                )
            } else {
                null
            }
            gesture.startDrag(copyCursor, dragImage, Point(-14, -14), files, listener)
        } catch (t: Throwable) {
            overlay?.close()
            throw t
        }
    }

    /** Entry point from [dragOutFiles]; replaced in headless UI tests. */
    internal var onBegin: (List<File>) -> Unit = ::begin

    /** Begins dragging [files] out of the window under the mouse, from where the mouse is now. */
    internal fun begin(files: List<File>) {
        val screen = MouseInfo.getPointerInfo()?.location ?: return
        val candidates = Window.getWindows().filter { it.isShowing && it.name != DRAG_GHOST_WINDOW_NAME }
        val activeWin = KeyboardFocusManager.getCurrentKeyboardFocusManager().activeWindow
            ?.takeIf { it.isShowing && it.name != DRAG_GHOST_WINDOW_NAME }
        // The mini player stays on top, so it comes first when overlapping windows contain the pointer.
        val window = candidates.filter { it.bounds.contains(screen) }
            .maxByOrNull {
                when {
                    it.isAlwaysOnTop -> 2
                    it === activeWin -> 1
                    else -> 0
                }
            }
            ?: activeWin
            ?: candidates.firstOrNull()
            ?: return
        val inWindow = Point(screen).also { SwingUtilities.convertPointFromScreen(it, window) }
        val component = SwingUtilities.getDeepestComponentAt(window, inWindow.x, inWindow.y) ?: window
        val at = SwingUtilities.convertPoint(window, inWindow, component)
        val press = MouseEvent(
            component, MouseEvent.MOUSE_DRAGGED, System.currentTimeMillis(), InputEvent.BUTTON1_DOWN_MASK,
            at.x, at.y, 1, false, MouseEvent.BUTTON1
        )
        val gesture = DragGestureEvent(Gesture(component, press), DnDConstants.ACTION_COPY, at, listOf(press))
        active = true
        // On Linux from where a sandboxed app (a Flatpak Telegram) can read them: see SandboxShare.
        runCatching { start(gesture, FileList(SandboxShare.offer(files))) }.onFailure { active = false }
    }

    /** What AWT needs to have recognised a drag: the drag itself was recognised by Compose. */
    private class Gesture(component: Component, event: MouseEvent) :
        DragGestureRecognizer(DragSource.getDefaultDragSource(), component, DnDConstants.ACTION_COPY) {
        init {
            appendEvent(event)
        }

        override fun registerListeners() {}
        override fun unregisterListeners() {}
    }
}

private var cachedCopyCursor: Cursor? = null
private var cachedCopyCursorAccent: Int = 0
private var cachedNoDropCursor: Cursor? = null

private fun linuxDragCursor(dropAllowed: Boolean, accentArgb: Int): Cursor? {
    if (!Platform.isLinux || GraphicsEnvironment.isHeadless()) return null
    return runCatching {
        val toolkit = Toolkit.getDefaultToolkit()
        val best = toolkit.getBestCursorSize(24, 24)
        if (best.width <= 0 || best.height <= 0) return null
        if (dropAllowed) {
            if (cachedCopyCursor != null && cachedCopyCursorAccent == accentArgb) return cachedCopyCursor
            val img = renderDragCursor(dropAllowed = true, accentArgb = accentArgb, width = best.width, height = best.height)
            toolkit.createCustomCursor(img, Point(4, 3), "lucense-copy-drop").also {
                cachedCopyCursor = it
                cachedCopyCursorAccent = accentArgb
            }
        } else {
            cachedNoDropCursor?.let { return it }
            val img = renderDragCursor(dropAllowed = false, accentArgb = accentArgb, width = best.width, height = best.height)
            toolkit.createCustomCursor(img, Point(4, 3), "lucense-copy-nodrop").also {
                cachedNoDropCursor = it
            }
        }
    }.getOrNull()
}

private fun renderDragCursor(dropAllowed: Boolean, accentArgb: Int, width: Int, height: Int): BufferedImage {
    val img = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
    val g = img.createGraphics()
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
    g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)

    // Clean modern pointer arrow
    val arrow = Path2D.Float().apply {
        moveTo(4f, 3f)
        lineTo(4f, 18f)
        lineTo(8.2f, 14.3f)
        lineTo(11f, 20f)
        lineTo(13.2f, 19f)
        lineTo(10.5f, 13.5f)
        lineTo(15.5f, 13.5f)
        closePath()
    }
    g.color = Color(0, 0, 0, 120)
    g.translate(1.0, 1.0)
    g.fill(arrow)
    g.translate(-1.0, -1.0)

    g.color = if (dropAllowed) Color(250, 250, 252, 255) else Color(205, 205, 214, 225)
    g.fill(arrow)
    g.stroke = BasicStroke(1.1f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
    g.color = Color(24, 24, 30, 235)
    g.draw(arrow)

    if (dropAllowed && width >= 22 && height >= 22) {
        val accent = Color(accentArgb, true)
        val cx = width - 7
        val cy = height - 7
        g.color = Color(accent.red, accent.green, accent.blue, 245)
        g.fillOval(cx - 5, cy - 5, 10, 10)
        g.stroke = BasicStroke(1f)
        g.color = Color(255, 255, 255, 220)
        g.drawOval(cx - 5, cy - 5, 10, 10)
        g.stroke = BasicStroke(1.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        g.drawLine(cx - 2, cy, cx + 2, cy)
        g.drawLine(cx, cy - 2, cx, cy + 2)
    }
    g.dispose()
    return img
}

/** Human-readable label shown on the drag-out badge next to the cursor. */
internal fun dragLabelFor(files: List<File>): String = when (files.size) {
    0 -> "Song"
    1 -> {
        val f = files.first()
        val raw = f.nameWithoutExtension.ifBlank { f.name }.ifBlank { "Song" }
        if (raw.length <= 34) raw else raw.take(33).trimEnd() + "\u2026"
    }
    else -> "${files.size} songs"
}

/** Positions the drag badge beside the cursor, flipping cleanly near monitor edges. */
internal fun clampDragOverlayPosition(
    pointerX: Int,
    pointerY: Int,
    overlayWidth: Int,
    overlayHeight: Int,
    screenBounds: Rectangle
): Point {
    val offsetX = 18
    val offsetY = 18
    val flipX = 14
    val flipY = 14

    var tx = pointerX + offsetX
    var ty = pointerY + offsetY
    if (tx + overlayWidth > screenBounds.x + screenBounds.width) {
        tx = pointerX - overlayWidth - flipX
    }
    if (ty + overlayHeight > screenBounds.y + screenBounds.height) {
        ty = pointerY - overlayHeight - flipY
    }
    val maxX = (screenBounds.x + screenBounds.width - overlayWidth).coerceAtLeast(screenBounds.x)
    val maxY = (screenBounds.y + screenBounds.height - overlayHeight).coerceAtLeast(screenBounds.y)
    return Point(tx.coerceIn(screenBounds.x, maxX), ty.coerceIn(screenBounds.y, maxY))
}

/** Renders a crisp floating pill badge showing the track name / count being dragged out. */
internal fun renderDragBadge(
    label: String,
    accentArgb: Int = 0xFFB078FF.toInt(),
    surfaceArgb: Int = 0xFF1A1A22.toInt(),
    textArgb: Int = 0xFFF5F5F5.toInt(),
    dropAllowed: Boolean = true
): BufferedImage {
    val cleanLabel = label.ifBlank { "Song" }
    val font = Font(Font.SANS_SERIF, Font.BOLD, 12)
    val probe = BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB)
    val probeG = probe.createGraphics()
    probeG.font = font
    val fm = probeG.fontMetrics
    val textW = fm.stringWidth(cleanLabel)
    probeG.dispose()

    val copyChipReserve = if (dropAllowed) 24 else 8
    val width = (textW + 46 + copyChipReserve).coerceIn(112, 300)
    val height = 34
    val image = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
    val g: Graphics2D = image.createGraphics()
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
    g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
    g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)

    val pillX = 1f
    val pillY = 1f
    val pillW = width - 2f
    val pillH = height - 2f
    val shape = RoundRectangle2D.Float(pillX, pillY, pillW, pillH, 16f, 16f)
    val accent = Color(accentArgb, true)
    val surfaceAlpha = if (dropAllowed) 0xEB else 0xC8
    val surface = Color((surfaceArgb and 0x00FFFFFF) or (surfaceAlpha shl 24), true)
    val textColor = Color((textArgb and 0x00FFFFFF) or ((if (dropAllowed) 0xFF else 0xB8) shl 24), true)

    g.color = surface
    g.fill(shape)

    // Subtle hairline top sheen for crisp separation on dark/light GNOME surfaces.
    val prevClip = g.clip
    g.clip = shape
    g.color = Color(255, 255, 255, if (dropAllowed) 28 else 14)
    g.stroke = BasicStroke(1f)
    g.drawLine(10, 2, width - 10, 2)
    g.clip = prevClip

    g.stroke = BasicStroke(1.25f)
    g.color = if (dropAllowed) {
        Color(accent.red, accent.green, accent.blue, 205)
    } else {
        Color(255, 255, 255, 72)
    }
    g.draw(shape)

    // Circular icon well + vector eighth-note (avoids font glyph fallback issues on Linux).
    g.color = if (dropAllowed) {
        Color(accent.red, accent.green, accent.blue, 52)
    } else {
        Color(255, 255, 255, 24)
    }
    g.fillOval(7, 6, 22, 22)
    val noteColor = if (dropAllowed) accent else Color(200, 200, 210, 170)
    g.color = noteColor
    val savedTx: AffineTransform = g.transform
    g.translate(16.2, 20.5)
    g.rotate(-0.32)
    g.fill(Ellipse2D.Float(-3.2f, -2.2f, 6.2f, 4.4f))
    g.transform = savedTx
    g.stroke = BasicStroke(1.55f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
    g.drawLine(19, 19, 19, 11)
    val flag = Path2D.Float().apply {
        moveTo(19f, 11f)
        curveTo(22.2f, 11.4f, 23.2f, 13.6f, 22.0f, 15.6f)
    }
    g.draw(flag)

    // Label safely clipped before optional copy chip.
    val labelRightPad = if (dropAllowed) 30 else 12
    g.setClip(35, 0, (width - 35 - labelRightPad).coerceAtLeast(16), height)
    g.color = textColor
    g.font = font
    val baseline = ((height - fm.height) / 2) + fm.ascent
    g.drawString(cleanLabel, 35, baseline)
    g.clip = prevClip

    if (dropAllowed) {
        val chipCx = width - 16
        val chipCy = height / 2
        g.color = Color(accent.red, accent.green, accent.blue, 220)
        g.fillOval(chipCx - 8, chipCy - 8, 16, 16)
        g.stroke = BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        g.color = Color(255, 255, 255, 245)
        g.drawLine(chipCx - 3, chipCy, chipCx + 3, chipCy)
        g.drawLine(chipCx, chipCy - 3, chipCx, chipCy + 3)
    }

    g.dispose()
    return image
}

/**
 * Lightweight non-focusable, click-through floating cursor badge used on X11/Wayland toolkits
 * where [DragSource.isDragImageSupported] is false. Marked `_NET_WM_WINDOW_TYPE_DND` with an
 * empty XShape input region on Linux so underlying drop targets always receive events.
 */
private class DragGhostOverlay(
    owner: Window?,
    label: String,
    accentArgb: Int,
    surfaceArgb: Int,
    textArgb: Int
) {
    private val dragSource = DragSource.getDefaultDragSource()
    private val allowedBadge = renderDragBadge(label, accentArgb, surfaceArgb, textArgb, dropAllowed = true)
    private val blockedBadge = renderDragBadge(label, accentArgb, surfaceArgb, textArgb, dropAllowed = false)

    @Volatile
    private var currentBadge: BufferedImage = allowedBadge

    @Volatile
    private var closed = false

    private val panel = object : JPanel() {
        init {
            isOpaque = false
        }

        override fun paintComponent(g: Graphics) {
            super.paintComponent(g)
            g.drawImage(currentBadge, 0, 0, null)
        }
    }

    private val window = JWindow(owner).apply {
        name = DRAG_GHOST_WINDOW_NAME
        type = Window.Type.POPUP
        focusableWindowState = false
        isAutoRequestFocus = false
        isAlwaysOnTop = true
        setSize(allowedBadge.width, allowedBadge.height)
        val supportsTranslucent = runCatching {
            graphicsConfiguration.device.isWindowTranslucencySupported(
                GraphicsDevice.WindowTranslucency.PERPIXEL_TRANSLUCENT
            )
        }.getOrDefault(false)
        if (supportsTranslucent) {
            runCatching { background = Color(0, 0, 0, 0) }
        } else {
            runCatching {
                shape = RoundRectangle2D.Float(
                    1f, 1f, allowedBadge.width - 2f, allowedBadge.height - 2f, 16f, 16f
                )
            }
        }
        contentPane = panel
    }

    private val motionListener = DragSourceMotionListener { event ->
        moveTo(event.x, event.y)
    }

    // Lightweight safety watchdog in case a compositor never delivers dragDropEnd.
    private val watchdogTimer = Timer(120) {
        if (!DragOut.active) close()
    }

    fun showAt(initialScreen: Point) {
        val showWork = Runnable {
            if (closed) return@Runnable
            moveTo(initialScreen.x, initialScreen.y)
            dragSource.addDragSourceMotionListener(motionListener)
            window.isVisible = true
            LinuxFrame.configureDragGhost(window)
            watchdogTimer.start()
        }
        if (SwingUtilities.isEventDispatchThread()) showWork.run()
        else runCatching { SwingUtilities.invokeAndWait(showWork) }
    }

    fun setDropAllowed(allowed: Boolean) {
        if (closed) return
        val next = if (allowed) allowedBadge else blockedBadge
        if (currentBadge === next) return
        currentBadge = next
        val update = Runnable {
            if (closed) return@Runnable
            if (window.width != next.width || window.height != next.height) {
                window.setSize(next.width, next.height)
            }
            panel.repaint()
        }
        if (SwingUtilities.isEventDispatchThread()) update.run() else SwingUtilities.invokeLater(update)
    }

    private fun moveTo(screenX: Int, screenY: Int) {
        if (closed) return
        val bounds = screenBoundsAt(screenX, screenY)
        val pos = clampDragOverlayPosition(screenX, screenY, window.width, window.height, bounds)
        if (window.x != pos.x || window.y != pos.y) {
            window.setLocation(pos.x, pos.y)
        }
    }

    private fun screenBoundsAt(x: Int, y: Int): Rectangle {
        val devices = runCatching { GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices }.getOrNull()
        if (!devices.isNullOrEmpty()) {
            for (d in devices) {
                val b = d.defaultConfiguration.bounds
                if (b.contains(x, y)) return b
            }
            return devices.first().defaultConfiguration.bounds
        }
        val size = Toolkit.getDefaultToolkit().screenSize
        return Rectangle(0, 0, size.width, size.height)
    }

    fun close() {
        if (closed) return
        closed = true
        val disposeWork = Runnable {
            watchdogTimer.stop()
            runCatching { dragSource.removeDragSourceMotionListener(motionListener) }
            runCatching {
                window.isVisible = false
                window.dispose()
            }
        }
        if (SwingUtilities.isEventDispatchThread()) disposeWork.run() else SwingUtilities.invokeLater(disposeWork)
    }
}

internal const val DRAG_OUT_HOLD_MS = 90L
internal val DRAG_OUT_MIN_DISTANCE = 10.dp
internal val DRAG_OUT_INSTANT_DISTANCE = 22.dp

/**
 * Whether a held pointer counts as a deliberate file drag-out: either dragged
 * firmly ([instantDistancePx]) right away, or held for [DRAG_OUT_HOLD_MS] and
 * moved at least [minDistancePx].
 */
internal fun shouldBeginFileDrag(
    elapsedMs: Long,
    distancePx: Float,
    minDistancePx: Float,
    instantDistancePx: Float = minDistancePx * (22f / 10f)
): Boolean = distancePx >= instantDistancePx || (elapsedMs >= DRAG_OUT_HOLD_MS && distancePx >= minDistancePx)

/**
 * Makes this a place songs can be dragged out from. [files] is asked for the
 * moment a drag starts, so a row in a selection can hand over the whole
 * selection. A plain click still clicks: the drag begins after a short hold
 * ([DRAG_OUT_HOLD_MS] + [DRAG_OUT_MIN_DISTANCE]) or an immediate pull past
 * [DRAG_OUT_INSTANT_DISTANCE].
 */
fun Modifier.dragOutFiles(files: () -> List<File>): Modifier = composed {
    // The same gesture from one frame to the next, so a place that redraws
    // all the time - the playing bar - doesn't drop a drag as it begins.
    val latest by rememberUpdatedState(files)
    pointerInput(Unit) {
        val minDistancePx = DRAG_OUT_MIN_DISTANCE.toPx()
        val instantDistancePx = DRAG_OUT_INSTANT_DISTANCE.toPx()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val initialButtons = currentEvent.buttons
            if (!initialButtons.isPrimaryPressed || initialButtons.isSecondaryPressed || initialButtons.isTertiaryPressed) {
                return@awaitEachGesture
            }
            val downId = down.id
            val downTime = down.uptimeMillis
            val downPos = down.position
            var started = false
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == downId } ?: break
                if (!change.pressed) {
                    if (started) change.consume()
                    break
                }
                if (!started) {
                    if (!event.buttons.isPrimaryPressed || event.buttons.isSecondaryPressed || event.buttons.isTertiaryPressed) {
                        break
                    }
                    if (shouldBeginFileDrag(
                            elapsedMs = change.uptimeMillis - downTime,
                            distancePx = (change.position - downPos).getDistance(),
                            minDistancePx = minDistancePx,
                            instantDistancePx = instantDistancePx
                        )
                    ) {
                        val list = latest().filter { it.isFile }
                        if (list.isEmpty()) break
                        started = true
                        change.consume()
                        DragOut.onBegin(list)
                    }
                } else {
                    change.consume()
                }
            }
        }
    }
}

/** Files, as Explorer and every other drop target on Windows and Linux reads them. */
internal class FileList(internal val files: List<File>) : Transferable {
    override fun getTransferDataFlavors(): Array<DataFlavor> = arrayOf(DataFlavor.javaFileListFlavor)

    override fun isDataFlavorSupported(flavor: DataFlavor): Boolean = flavor == DataFlavor.javaFileListFlavor

    override fun getTransferData(flavor: DataFlavor): Any {
        if (!isDataFlavorSupported(flavor)) throw UnsupportedFlavorException(flavor)
        return files
    }
}
