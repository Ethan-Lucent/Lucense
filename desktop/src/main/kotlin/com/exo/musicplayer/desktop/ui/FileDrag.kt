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
import java.awt.BasicStroke
import java.awt.Component
import java.awt.Font
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.GraphicsEnvironment
import java.awt.KeyboardFocusManager
import java.awt.MouseInfo
import java.awt.Point
import java.awt.RenderingHints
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
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import java.io.File
import javax.swing.JPanel
import javax.swing.JWindow
import javax.swing.SwingUtilities
import javax.swing.Timer
import com.exo.musicplayer.desktop.system.SandboxShare

/**
 * Songs dragged out of Lucense as their files: onto the desktop or into a
 * folder, a chat, an editor. Always a copy - the library's own files never
 * move because of a drag.
 *
 * Started through AWT rather than Compose's dragAndDropSource: Compose 1.7.3
 * always asks Swing for a *move*, and Swing quietly drops a drag whose source
 * offers only a copy - so nothing happened at all. Offering a move as well
 * would let Explorer move the song out of the music folder.
 */
object DragOut {
    /** While one of Lucense's own drags is under way, so the window doesn't take it back as an import. */
    @Volatile
    var active: Boolean = false

    /** Starts the OS drag; replaced in a test, which can't let one start on a live desktop. */
    internal var start: (DragGestureEvent, Transferable) -> Unit = { gesture, files ->
        val rawFiles = (files as? FileList)?.files.orEmpty()
        val label = dragLabelFor(rawFiles)
        val badge = runCatching {
            renderDragBadge(
                label = label,
                accentArgb = Palette.Accent.toArgb(),
                surfaceArgb = Palette.Raised.toArgb(),
                textArgb = Palette.Text.toArgb()
            )
        }.getOrElse { renderDragBadge(label = label) }

        val overlay = if (!DragSource.isDragImageSupported() && !GraphicsEnvironment.isHeadless()) {
            runCatching { DragGhostOverlay(badge).also { it.showAtCurrentPointer() } }.getOrNull()
        } else {
            null
        }

        val listener = object : DragSourceAdapter() {
            override fun dragEnter(dsde: DragSourceDragEvent) {
                dsde.dragSourceContext.cursor =
                    if (dsde.dropAction != DnDConstants.ACTION_NONE) DragSource.DefaultCopyDrop else DragSource.DefaultCopyNoDrop
            }

            override fun dragOver(dsde: DragSourceDragEvent) {
                dsde.dragSourceContext.cursor =
                    if (dsde.dropAction != DnDConstants.ACTION_NONE) DragSource.DefaultCopyDrop else DragSource.DefaultCopyNoDrop
            }

            override fun dropActionChanged(dsde: DragSourceDragEvent) {
                dsde.dragSourceContext.cursor =
                    if (dsde.dropAction != DnDConstants.ACTION_NONE) DragSource.DefaultCopyDrop else DragSource.DefaultCopyNoDrop
            }

            override fun dragExit(dse: DragSourceEvent) {
                dse.dragSourceContext.cursor = DragSource.DefaultCopyNoDrop
            }

            override fun dragDropEnd(event: DragSourceDropEvent) {
                active = false
                overlay?.close()
            }
        }

        try {
            val dragImage = if (DragSource.isDragImageSupported()) badge else null
            gesture.startDrag(DragSource.DefaultCopyDrop, dragImage, Point(-14, -14), files, listener)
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
        // The mini player stays on top, so it comes first when the two overlap.
        val window = Window.getWindows().filter { it.isShowing && it.bounds.contains(screen) }
            .maxByOrNull { if (it.isAlwaysOnTop) 1 else 0 }
            ?: KeyboardFocusManager.getCurrentKeyboardFocusManager().activeWindow
            ?: Window.getWindows().firstOrNull { it.isShowing }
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

/** Renders a crisp floating pill badge showing the track name / count being dragged out. */
internal fun renderDragBadge(
    label: String,
    accentArgb: Int = 0xFFB078FF.toInt(),
    surfaceArgb: Int = 0xFF1A1A22.toInt(),
    textArgb: Int = 0xFFF5F5F5.toInt()
): BufferedImage {
    val cleanLabel = label.ifBlank { "Song" }
    val font = Font(Font.SANS_SERIF, Font.BOLD, 12)
    val probe = BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB)
    val probeG = probe.createGraphics()
    probeG.font = font
    val fm = probeG.fontMetrics
    val textW = fm.stringWidth(cleanLabel)
    probeG.dispose()

    val width = (textW + 52).coerceIn(104, 280)
    val height = 34
    val image = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
    val g: Graphics2D = image.createGraphics()
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
    g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)

    val shape = RoundRectangle2D.Float(1f, 1f, width - 2f, height - 2f, 16f, 16f)
    val surface = java.awt.Color((surfaceArgb and 0x00FFFFFF) or (0xE8 shl 24), true)
    val accent = java.awt.Color(accentArgb, true)
    val text = java.awt.Color(textArgb, true)

    g.color = surface
    g.fill(shape)
    g.stroke = BasicStroke(1.25f)
    g.color = java.awt.Color(accent.red, accent.green, accent.blue, 190)
    g.draw(shape)

    // Small circular music note pill on the left
    g.color = java.awt.Color(accent.red, accent.green, accent.blue, 50)
    g.fillOval(7, 6, 22, 22)
    g.color = accent
    g.font = Font(Font.SANS_SERIF, Font.BOLD, 12)
    g.drawString("\u266A", 14, 21)

    // Clip label safely within badge width
    g.clipRect(34, 0, width - 44, height)
    g.color = text
    g.font = font
    val baseline = ((height - fm.height) / 2) + fm.ascent
    g.drawString(cleanLabel, 35, baseline)
    g.dispose()
    return image
}

/**
 * Lightweight non-focusable floating cursor badge used on X11/Wayland toolkits where
 * [DragSource.isDragImageSupported] is false, offset from the pointer hotspot so drop
 * targets underneath always receive normal drag-over and drop events.
 */
private class DragGhostOverlay(private val badge: BufferedImage) {
    private val dragSource = DragSource.getDefaultDragSource()
    private val window = JWindow().apply {
        type = Window.Type.POPUP
        focusableWindowState = false
        isAlwaysOnTop = true
        setSize(badge.width, badge.height)
        runCatching { background = java.awt.Color(0, 0, 0, 0) }
        contentPane = object : JPanel() {
            init {
                isOpaque = false
            }

            override fun paintComponent(g: Graphics) {
                super.paintComponent(g)
                g.drawImage(badge, 0, 0, null)
            }
        }
    }

    private val motionListener = DragSourceMotionListener { event ->
        moveTo(event.x, event.y)
    }

    private val pollTimer = Timer(16) {
        if (!DragOut.active) {
            close()
            return@Timer
        }
        MouseInfo.getPointerInfo()?.location?.let { moveTo(it.x, it.y) }
    }

    @Volatile
    private var closed = false

    fun showAtCurrentPointer() {
        SwingUtilities.invokeLater {
            if (closed) return@invokeLater
            MouseInfo.getPointerInfo()?.location?.let { moveTo(it.x, it.y) }
            dragSource.addDragSourceMotionListener(motionListener)
            window.isVisible = true
            pollTimer.start()
        }
    }

    private fun moveTo(screenX: Int, screenY: Int) {
        if (closed) return
        val tx = screenX + 18
        val ty = screenY + 18
        if (window.x != tx || window.y != ty) {
            window.setLocation(tx, ty)
        }
    }

    fun close() {
        if (closed) return
        closed = true
        val disposeWork = Runnable {
            pollTimer.stop()
            runCatching { dragSource.removeDragSourceMotionListener(motionListener) }
            runCatching {
                window.isVisible = false
                window.dispose()
            }
        }
        if (SwingUtilities.isEventDispatchThread()) disposeWork.run() else SwingUtilities.invokeLater(disposeWork)
    }
}

internal const val DRAG_OUT_HOLD_MS = 280L
internal val DRAG_OUT_MIN_DISTANCE = 14.dp

/** Whether a held pointer has both stayed down long enough and moved far enough to count as a deliberate drag-out. */
internal fun shouldBeginFileDrag(elapsedMs: Long, distancePx: Float, minDistancePx: Float): Boolean =
    elapsedMs >= DRAG_OUT_HOLD_MS && distancePx >= minDistancePx

/**
 * Makes this a place songs can be dragged out from. [files] is asked for the
 * moment a drag starts, so a row in a selection can hand over the whole
 * selection. A plain click still clicks: the drag begins only after the primary
 * button has been held for [DRAG_OUT_HOLD_MS] and dragged at least [DRAG_OUT_MIN_DISTANCE].
 */
fun Modifier.dragOutFiles(files: () -> List<File>): Modifier = composed {
    // The same gesture from one frame to the next, so a place that redraws
    // all the time - the playing bar - doesn't drop a drag as it begins.
    val latest by rememberUpdatedState(files)
    pointerInput(Unit) {
        val minDistancePx = DRAG_OUT_MIN_DISTANCE.toPx()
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
                            minDistancePx = minDistancePx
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
