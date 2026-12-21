package com.exo.musicplayer.desktop.ui

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.TooltipArea
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.Brush
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusEventModifierNode
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.sign
import kotlinx.coroutines.delay
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequesterModifierNode
import androidx.compose.ui.focus.requestFocus
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.animation.animateColorAsState

/**
 * The small pieces every screen shares.
 *
 * Hand-built rather than Material's buttons and text fields: Material's desktop
 * defaults are sized for touch, and mixing 56dp-tall inputs into a dense desktop
 * layout is exactly what makes a port look like a port.
 */

/**
 * Buttons and text fields share one height, so a button beside a field lines up
 * with it instead of sitting a few pixels short.
 */
private val CONTROL_HEIGHT = 34.dp

@Composable
fun AccentButton(
    label: String,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    /** A line on what it does, shown when the mouse rests on it; see [Noted]. */
    note: String? = null,
    onClick: () -> Unit
) = Noted(null, note) { AccentChip(label, enabled, icon, onClick) }

/**
 * Expands the pointer hover and click area by [slopX]/[slopY] on each side
 * without changing the visual footprint in its parent layout.
 *
 * The visual sits inset inside the expanded interactive box while the outer
 * layout reports only the visual's own width and height and offsets the box
 * by (-slopX, -slopY). Keep slop <= half the gap between neighbours so
 * adjacent controls meet cleanly in the gap and never clip into each other.
 */
@Composable
internal fun HitSlopBox(
    interactionSource: MutableInteractionSource,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    slopX: Dp = 3.dp,
    slopY: Dp = 3.dp,
    enabled: Boolean = true,
    role: Role? = Role.Button,
    content: @Composable BoxScope.() -> Unit
) {
    Layout(
        modifier = modifier,
        content = {
            Box(
                Modifier
                    .hoverable(interactionSource, enabled = enabled)
                    .then(if (enabled) Modifier.pointerHoverIcon(PointerIcon.Hand) else Modifier)
                    .clickable(
                        interactionSource = interactionSource,
                        indication = null,
                        enabled = enabled,
                        role = role,
                        onClick = onClick
                    )
                    .padding(horizontal = slopX, vertical = slopY),
                contentAlignment = Alignment.Center,
                content = content
            )
        }
    ) { measurables, constraints ->
        val sx = slopX.roundToPx()
        val sy = slopY.roundToPx()
        val expanded = Constraints(
            minWidth = (constraints.minWidth + sx * 2).coerceAtLeast(0),
            maxWidth = if (constraints.hasBoundedWidth) constraints.maxWidth + sx * 2 else Constraints.Infinity,
            minHeight = (constraints.minHeight + sy * 2).coerceAtLeast(0),
            maxHeight = if (constraints.hasBoundedHeight) constraints.maxHeight + sy * 2 else Constraints.Infinity
        )
        val placeable = measurables.single().measure(expanded)
        val w = (placeable.width - sx * 2).coerceIn(constraints.minWidth, constraints.maxWidth)
        val h = (placeable.height - sy * 2).coerceIn(constraints.minHeight, constraints.maxHeight)
        layout(w, h) {
            placeable.placeRelative(-sx, -sy)
        }
    }
}

@Composable
private fun AccentChip(
    label: String,
    enabled: Boolean,
    icon: ImageVector?,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val background by animateColorAsState(
        when {
            !enabled -> Palette.Hover
            hovered -> Palette.Accent
            else -> Palette.Button
        },
        Motion.quick(),
        label = "button"
    )
    val shape = if (Glass.on) PILL_SHAPE else CHIP_SHAPE
    HitSlopBox(
        interactionSource = interaction,
        enabled = enabled,
        slopX = 3.dp,
        slopY = 3.dp,
        onClick = onClick
    ) {
        Row(
            Modifier
                .heightIn(min = CONTROL_HEIGHT)
                .clip(shape)
                .background(background)
                .then(
                    if (Glass.on) {
                        // Coloured glass: lit from above, with the same bright edge as the panes.
                        Modifier
                            .background(GLASS_CHIP_SHEEN)
                            .border(1.dp, glassEdge(1.2f), shape)
                    } else {
                        val rim = Color.White.copy(alpha = if (hovered && enabled) 0.26f else 0.12f)
                        Modifier
                            .background(if (enabled) SOLID_CHIP_SHEEN_ENABLED else SOLID_CHIP_SHEEN_DISABLED)
                            .border(1.dp, rim, shape)
                    }
                )
                .padding(horizontal = 16.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val tint by animateColorAsState(
                when {
                    !enabled -> Palette.TextFaint
                    hovered -> Palette.OnAccent
                    else -> Palette.OnButton
                },
                Motion.quick(),
                label = "button text"
            )
            if (icon != null) {
                Icon(icon, null, Modifier.size(15.dp), tint = tint)
                Spacer(Modifier.width(8.dp))
            }
            Text(
                label,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = tint
            )
        }
    }
}

/**
 * The width the page has to work with, so its parts can give way on a small
 * window: buttons down to their icons, a table down to fewer columns.
 *
 * In steps rather than exact: the widest of [PANE_STEPS] the page reaches,
 * so it only changes when one of them is crossed. The exact width changes on
 * every pixel of a resize, and each change rebuilt everything under it. So
 * compare it only with one of the steps; add a step for a new threshold.
 */
val LocalPaneWidth = compositionLocalOf { 10_000.dp }

/** The widths the page's layout changes at: the album column, the header's buttons. */
val PANE_STEPS = listOf(640.dp, 860.dp)

/**
 * The whole window's width, for the parts that span it: the playback bar and
 * the sidebar. In steps, as [LocalPaneWidth] is: compare it only with one of
 * [WINDOW_STEPS].
 */
val LocalWindowWidth = compositionLocalOf { 10_000.dp }

/** The widths the window's layout changes at: the playback bar's two, and the sidebar's. */
val WINDOW_STEPS = listOf(900.dp, 1000.dp, 1100.dp)

/** This width as the widest of [steps] it reaches, or nothing below the first. */
fun Dp.steppedAt(steps: List<Dp>): Dp = steps.lastOrNull { this >= it } ?: 0.dp

/** A ghost button showing only its [icon], its words in a tooltip: for a page with no room. */
@Composable
fun IconGhostButton(
    label: String,
    icon: ImageVector,
    enabled: Boolean = true,
    /** A line on what it does, under the name in the tooltip; see [Noted]. */
    note: String? = null,
    onClick: () -> Unit
) = Noted(label, note, iconOnly = true) { IconChip(label, icon, enabled, onClick) }

/** [IconGhostButton] without the note, for a control that is wrapped in [Noted] by something else. */
@Composable
internal fun IconChip(label: String, icon: ImageVector, enabled: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val fill by animateColorAsState(hoverFill(hovered && enabled), Motion.quick(), label = "icon-chip-fill")
    val edge by animateColorAsState(
        if (hovered && enabled) lerp(Palette.Line, Palette.Accent, 0.40f) else Palette.Line,
        Motion.quick(),
        label = "icon-chip-edge"
    )
    HitSlopBox(
        interactionSource = interaction,
        enabled = enabled,
        slopX = 3.dp,
        slopY = 3.dp,
        onClick = onClick
    ) {
        Box(
            Modifier
                .size(CONTROL_HEIGHT)
                .then(
                    if (Glass.on) {
                        Modifier.glassChip(PILL_SHAPE, fill = if (hovered && enabled) 0.14f else 0.06f)
                    } else {
                        Modifier
                            .clip(CHIP_SHAPE)
                            .background(fill)
                            .border(1.dp, edge, CHIP_SHAPE)
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, label, Modifier.size(15.dp), tint = if (!enabled) Palette.TextFaint else if (hovered) Palette.Text else Palette.TextDim)
        }
    }
}

/**
 * The one hover note for every control: [name] in bold over a [note] in dim
 * type, in a small bubble once the mouse has rested on [content] for a
 * moment. What shows follows [noteLines]: with notes switched off a control
 * that is only an icon ([iconOnly]) still shows its name, and one with a word
 * on it shows nothing. A null [name] or [note] leaves that line out, so a
 * button with a visible label gives just a note.
 *
 * Wrap the control, not a part of it, so the whole of it is the hover target.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Noted(name: String?, note: String?, iconOnly: Boolean = false, content: @Composable () -> Unit) {
    val lines = noteLines(name, note, iconOnly, Notes.on)
    if (lines.isEmpty()) {
        content()
        return
    }
    // Whenever there is anything to show, the name - if there is one - comes first.
    val named = !name.isNullOrBlank()
    TooltipArea(
        delayMillis = NOTE_DELAY_MS,
        tooltip = {
            Column(
                Modifier
                    .widthIn(max = 280.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Palette.Raised)
                    .border(1.dp, Palette.Line, RoundedCornerShape(6.dp))
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                lines.forEachIndexed { i, line ->
                    if (named && i == 0) {
                        Text(
                            line,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = Palette.Text
                        )
                    } else {
                        Text(
                            line,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (named) Palette.TextDim else Palette.Text
                        )
                    }
                }
            }
        },
        content = content
    )
}

/** How long the mouse rests before a note shows; the same as a menu row's. */
private const val NOTE_DELAY_MS = 600

@Composable
fun GhostButton(
    label: String,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    /** A line on what it does, shown when the mouse rests on it; see [Noted]. */
    note: String? = null,
    onClick: () -> Unit
) = Noted(null, note) { GhostChip(label, enabled, icon, onClick) }

@Composable
private fun GhostChip(
    label: String,
    enabled: Boolean,
    icon: ImageVector?,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val fill by animateColorAsState(hoverFill(hovered && enabled), Motion.quick(), label = "ghost-fill")
    val edge by animateColorAsState(
        if (hovered && enabled) lerp(Palette.Line, Palette.Accent, 0.40f) else Palette.Line,
        Motion.quick(),
        label = "ghost-edge"
    )
    HitSlopBox(
        interactionSource = interaction,
        enabled = enabled,
        slopX = 3.dp,
        slopY = 3.dp,
        onClick = onClick
    ) {
        Row(
            Modifier
                .heightIn(min = CONTROL_HEIGHT)
                .then(
                    if (Glass.on) {
                        Modifier.glassChip(PILL_SHAPE, fill = if (hovered && enabled) 0.14f else 0.06f)
                    } else {
                        Modifier
                            .clip(CHIP_SHAPE)
                            .background(fill)
                            .border(1.dp, edge, CHIP_SHAPE)
                    }
                )
                .padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val tint = if (!enabled) Palette.TextFaint else if (hovered) Palette.Text else Palette.TextDim
            if (icon != null) {
                Icon(icon, null, Modifier.size(14.dp), tint = tint)
                Spacer(Modifier.width(7.dp))
            }
            Text(
                label,
                style = MaterialTheme.typography.bodySmall,
                color = tint,
                // A squeezed Row would otherwise break this one character per line.
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

/** A bordered panel — the desktop equivalent of the phone's cards. */
@Composable
fun Panel(
    modifier: Modifier = Modifier,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit
) {
    val shape = if (Glass.on) PANEL_GLASS_SHAPE else PANEL_SOLID_SHAPE
    Column(
        modifier
            .then(
                if (Glass.on) {
                    Modifier.glassChip(shape, fill = 0.05f)
                } else {
                    Modifier
                        .clip(shape)
                        .background(Palette.Raised)
                        .background(if (Palette.isLight) PANEL_SHEEN_LIGHT else PANEL_SHEEN_DARK)
                        .border(1.dp, Palette.Line, shape)
                }
            )
            .padding(18.dp),
        content = content
    )
}

@Composable
fun SectionTitle(text: String, trailing: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text,
            style = MaterialTheme.typography.titleMedium,
            color = Palette.Text,
            modifier = Modifier.weight(1f)
        )
        trailing?.invoke()
    }
}

/**
 * A section whose [content] is tucked under its [title] until the title is
 * clicked: for what most people never need, so the page stays short. Opens
 * and closes in 140 ms, as the seek ball's does. Whether it is open is
 * remembered across the page being left and come back to. The title takes
 * the keyboard's focus; Enter or Space opens and closes it.
 */
@Composable
fun Collapsible(
    title: String,
    startOpen: Boolean = false,
    note: String? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    var open by rememberSaveable(title) { mutableStateOf(startOpen) }
    val turn by animateFloatAsState(if (open) 90f else 0f, tween(140), label = "collapsible chevron")
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    var focused by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        Noted(null, note) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(7.dp))
                    .background(hoverFill(hovered || focused))
                    .hoverable(interaction)
                    .onFocusChanged { focused = it.isFocused }
                    // Ahead of the click handling, which would otherwise take Enter too and toggle twice.
                    .onPreviewKeyEvent { event ->
                        val pressed = event.type == KeyEventType.KeyDown &&
                            (event.key == Key.Enter || event.key == Key.NumPadEnter || event.key == Key.Spacebar)
                        if (pressed) open = !open
                        pressed
                    }
                    .clickable(role = Role.Button) { open = !open }
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Default.ChevronRight,
                    null,
                    Modifier.size(20.dp).rotate(turn),
                    tint = Palette.TextDim
                )
                Spacer(Modifier.width(6.dp))
                Text(title, style = MaterialTheme.typography.titleMedium, color = Palette.Text)
            }
        }
        AnimatedVisibility(
            visible = open,
            enter = expandVertically(tween(140)) + fadeIn(tween(140)),
            exit = shrinkVertically(tween(140)) + fadeOut(tween(140))
        ) {
            Column(Modifier.fillMaxWidth(), content = content)
        }
    }
}

@Composable
fun Hint(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = Palette.TextDim,
        modifier = modifier
    )
}

/**
 * Whether a text box holds the keyboard, in the window that has it.
 *
 * The window claims a few keys before anything else sees them, which is right
 * for Ctrl+A over the song list and wrong the moment someone is typing in a
 * box: there, Ctrl+A means the text in it. The window stands back while this
 * is set, which also hands back Ctrl+C, Ctrl+V, Ctrl+X, Ctrl+Z, Home, End and
 * shift-selection, all of which the text field has always known how to do -
 * and the space bar, the arrows and the one-letter shortcuts, which a text box
 * types rather than claims, so they used to reach the window too: a space in a
 * search box paused the music, and an "m" muted it.
 *
 * Every text box takes part through [typingField]. Boxes are counted rather
 * than sharing one flag, so focus going straight from one box to another, or a
 * focused box leaving the screen, can't leave it stuck either way; and a box
 * only counts while its own window is the one in front.
 *
 * UI thread only.
 */
object Typing {
    private val holders = LinkedHashSet<TypingNode>()

    val active: Boolean get() = holders.any { it.inFocusedWindow }

    internal fun hold(node: TypingNode) {
        holders += node
    }

    internal fun release(node: TypingNode) {
        holders -= node
    }
}

/** Counts this text field as [Typing] while it has the focus. */
fun Modifier.typingField(): Modifier = this then TypingElement

private object TypingElement : ModifierNodeElement<TypingNode>() {
    override fun create() = TypingNode()
    override fun update(node: TypingNode) = Unit
    override fun hashCode(): Int = "typingField".hashCode()
    override fun equals(other: Any?): Boolean = other === this
}

internal class TypingNode : Modifier.Node(), FocusEventModifierNode, CompositionLocalConsumerModifierNode {
    private var window: WindowInfo? = null

    /** Whether this box's window is the one the keyboard goes to. */
    val inFocusedWindow: Boolean get() = window?.isWindowFocused ?: true

    override fun onAttach() {
        window = currentValueOf(LocalWindowInfo)
    }

    override fun onFocusEvent(focusState: FocusState) {
        if (focusState.isFocused) Typing.hold(this) else Typing.release(this)
    }

    override fun onDetach() {
        Typing.release(this)
        window = null
    }
}

/**
 * The search box on the page in front, for Ctrl+F.
 *
 * A box marked [searchBox] joins while it is on screen. Only the page in front
 * is composed at all, so on any page there is one - the Library's, an album
 * page's, Identify's - and the newest one in the focused window is the one
 * asked for. UI thread only.
 */
object SearchBoxes {
    private val boxes = ArrayList<SearchBoxNode>()

    internal fun add(node: SearchBoxNode) {
        boxes += node
    }

    internal fun remove(node: SearchBoxNode) {
        boxes -= node
    }

    /** Puts the keyboard in the page's search box; false when the page has none. */
    fun focus(): Boolean = boxes.lastOrNull { it.inFocusedWindow }?.requestFocus() ?: false
}

/** Makes this text field the one Ctrl+F goes to while it is on screen. */
fun Modifier.searchBox(): Modifier = this then SearchBoxElement

private object SearchBoxElement : ModifierNodeElement<SearchBoxNode>() {
    override fun create() = SearchBoxNode()
    override fun update(node: SearchBoxNode) = Unit
    override fun hashCode(): Int = "searchBox".hashCode()
    override fun equals(other: Any?): Boolean = other === this
}

internal class SearchBoxNode : Modifier.Node(), FocusRequesterModifierNode, CompositionLocalConsumerModifierNode {
    private var window: WindowInfo? = null

    val inFocusedWindow: Boolean get() = window?.isWindowFocused ?: true

    override fun onAttach() {
        window = currentValueOf(LocalWindowInfo)
        SearchBoxes.add(this)
    }

    override fun onDetach() {
        SearchBoxes.remove(this)
        window = null
    }
}

/**
 * Single-line input styled for a dense layout.
 *
 * Escape leaves it - the keyboard goes back to the window, so the space bar
 * plays and pauses again - and [search] makes it the box Ctrl+F jumps to.
 */
@Composable
fun TextInput(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    leading: ImageVector? = null,
    singleLine: Boolean = true,
    search: Boolean = false,
    onSubmit: (() -> Unit)? = null
) {
    val focus = LocalFocusManager.current
    Row(
        modifier
            .heightIn(min = CONTROL_HEIGHT)
            .then(
                if (Glass.on) {
                    Modifier.glassChip(RoundedCornerShape(12.dp), fill = 0.06f)
                } else {
                    Modifier
                        .clip(RoundedCornerShape(7.dp))
                        .background(Palette.Content)
                        .border(1.dp, Palette.Line, RoundedCornerShape(7.dp))
                }
            )
            .padding(horizontal = 11.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (leading != null) {
            Icon(leading, null, Modifier.size(15.dp), tint = Palette.TextFaint)
            Spacer(Modifier.width(8.dp))
        }
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) {
                Text(
                    placeholder,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Palette.TextFaint
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = singleLine,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = Palette.Text),
                cursorBrush = SolidColor(Palette.Accent),
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (search) Modifier.searchBox() else Modifier)
                    .typingField()
                    .leaveOnEscape(focus)
                    .then(
                        if (onSubmit == null) {
                            Modifier
                        } else {
                            Modifier.onEnter(onSubmit)
                        }
                    )
            )
        }
    }
}

/** Escape leaves the box, rather than doing whatever Escape does elsewhere while still in it. */
fun Modifier.leaveOnEscape(focus: FocusManager): Modifier = onPreviewKeyEvent { event ->
    if (event.type == KeyEventType.KeyDown && event.key == Key.Escape) {
        focus.clearFocus()
        true
    } else {
        false
    }
}

/** Enter submits — expected on desktop, and absent from BasicTextField. */
private fun Modifier.onEnter(action: () -> Unit): Modifier = onPreviewKeyEvent { event ->
    if (event.type == KeyEventType.KeyDown &&
        (event.key == Key.Enter || event.key == Key.NumPadEnter)
    ) {
        action()
        true
    } else {
        false
    }
}

@Composable
fun CheckRow(
    label: String,
    checked: Boolean,
    enabled: Boolean = true,
    note: String? = null,
    onToggle: (Boolean) -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(hoverFill(hovered && enabled))
            .hoverable(interaction, enabled = enabled)
            .then(if (enabled) Modifier.pointerHoverIcon(PointerIcon.Hand) else Modifier)
            .clickable(enabled = enabled) { onToggle(!checked) }
            .padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(15.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(if (checked) Palette.Accent else Color.Transparent)
                .border(
                    1.5.dp,
                    // The line colour disappeared into the panel; an empty box has
                    // to be seen to be clicked.
                    if (checked) Palette.Accent else Palette.TextFaint,
                    RoundedCornerShape(4.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            if (checked) {
                Icon(Icons.Default.Check, null, Modifier.size(11.dp), tint = Palette.OnAccent)
            }
        }
        Spacer(Modifier.width(10.dp))
        Column {
            Text(
                label,
                style = MaterialTheme.typography.bodyMedium,
                color = if (enabled) Palette.Text else Palette.TextFaint
            )
            if (note != null) {
                Text(note, style = MaterialTheme.typography.labelSmall, color = Palette.TextFaint)
            }
        }
    }
}

@Composable
fun ThinProgress(progress: Float?, modifier: Modifier = Modifier) {
    if (progress == null) {
        LinearProgressIndicator(
            modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)),
            color = Palette.Accent,
            trackColor = Palette.Line
        )
    } else {
        Box(
            modifier
                .fillMaxWidth()
                .height(3.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(Palette.Line)
        ) {
            val accent = Palette.Accent
            val accentSoft = Palette.AccentSoft
            val barBrush = remember(accent, accentSoft) { Brush.horizontalGradient(listOf(accentSoft, accent)) }
            Box(
                Modifier
                    .fillMaxWidth(progress.coerceIn(0f, 1f))
                    .height(3.dp)
                    .clip(THIN_PROGRESS_SHAPE)
                    .background(barBrush)
            )
        }
    }
}

/** Centred "nothing here yet" block, used by several screens. */
@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    body: String,
    action: (@Composable () -> Unit)? = null
) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 56.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, null, Modifier.size(40.dp), tint = Palette.TextFaint)
        Spacer(Modifier.height(14.dp))
        Text(title, style = MaterialTheme.typography.titleLarge, color = Palette.Text)
        Spacer(Modifier.height(6.dp))
        Text(
            body,
            style = MaterialTheme.typography.bodySmall,
            color = Palette.TextDim,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
        if (action != null) {
            Spacer(Modifier.height(16.dp))
            action()
        }
    }
}

/**
 * A thin line with a ball on it: the seek bar and the volume.
 *
 * Drawn rather than laid out. The seek bar before this put its ball inside a
 * box as wide as the played part of the song, so at the very start that box
 * was nothing wide and squeezed the ball down to a sliver, and the ball's layer
 * was inset where the line was not, so at the end the line carried on past it.
 * Here the line and the ball come from the same two numbers - where the travel
 * starts and where it ends - so the ball sits exactly on the end of the played
 * part all the way from nothing to everything.
 *
 * The travel is inset by the ball's largest radius, so the ball never leaves
 * the control however far it goes, and the pointer is mapped through the same
 * inset, so what is under the mouse is what gets chosen.
 *
 * A press is followed wherever the mouse goes until the button comes up, well
 * off the control included, and meanwhile the line shows the pointer rather
 * than the thing it controls. After letting go it holds the chosen value until
 * that thing has caught up - a seek takes the playback thread a moment - rather
 * than showing the old value for a frame and then the new one, which is what
 * read as the bar bugging in and out.
 */
@Composable
fun LineSlider(
    value: Float,
    onSet: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    live: Boolean = false,
    from: Float = 0f,
    wheelStep: Float = 0f,
    onWheelSteps: ((Int) -> Unit)? = null,
    restColor: Color = Palette.Accent,
    activeColor: Color = restColor,
    onPreview: (Float?) -> Unit = {}
) {
    // The gesture and wheel handlers are started once and outlive any single
    // composition, so they read these rather than whatever was current when
    // they began. Without it the wheel steps from a stale value every time.
    val latestValue by rememberUpdatedState(value)
    val latestSet by rememberUpdatedState(onSet)
    val latestPreview by rememberUpdatedState(onPreview)
    val latestWheelSteps by rememberUpdatedState(onWheelSteps)

    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    var dragging by remember { mutableStateOf<Float?>(null) }
    var holding by remember { mutableStateOf<Float?>(null) }

    // Let go of the held value once the real one arrives - or after a moment
    // regardless, because a seek clamped short of the end never lands exactly
    // where it was dropped, and the line must not stay pinned there for ever.
    LaunchedEffect(value, holding) {
        val held = holding ?: return@LaunchedEffect
        if (abs(value - held) < SLIDER_CATCH_UP) holding = null
    }
    LaunchedEffect(holding) {
        if (holding != null) {
            delay(SLIDER_HOLD_MS)
            holding = null
        }
    }
    val preview = dragging ?: holding
    LaunchedEffect(preview) { latestPreview(preview) }

    val shown = (preview ?: value).coerceIn(0f, 1f)
    val engaged = enabled && (hovered || dragging != null)
    // Eased rather than switched, so crossing the edge of the control does not
    // make the ball flick between two sizes.
    val emphasis by animateFloatAsState(if (engaged) 1f else 0f, tween(140))
    val colour = lerp(restColor, activeColor, emphasis)
    val line = Palette.Line

    Box(
        modifier
            .height(24.dp)
            .hoverable(interaction, enabled)
            .then(if (enabled) Modifier.pointerHoverIcon(PointerIcon.Hand) else Modifier)
            .pointerInput(enabled, live) {
                if (!enabled) return@pointerInput
                val inset = SLIDER_INSET.toPx()
                fun at(x: Float): Float =
                    ((x - inset) / (size.width - 2 * inset).coerceAtLeast(1f)).coerceIn(0f, 1f)
                followPress(
                    at = ::at,
                    onMove = {
                        dragging = it
                        if (live) latestSet(it)
                    },
                    onRelease = {
                        holding = it
                        latestSet(it)
                    },
                    onEnd = { dragging = null }
                )
            }
            .pointerInput(enabled, wheelStep, onWheelSteps != null) {
                if (!enabled || (wheelStep <= 0f && latestWheelSteps == null)) return@pointerInput
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        if (event.type != PointerEventType.Scroll) continue
                        val dy = event.changes.firstOrNull()?.scrollDelta?.y ?: 0f
                        if (dy == 0f) continue
                        val stepHandler = latestWheelSteps
                        if (stepHandler != null) {
                            stepHandler((-sign(dy)).toInt())
                        } else {
                            latestSet((latestValue - sign(dy) * wheelStep).coerceIn(0f, 1f))
                        }
                        event.changes.forEach { it.consume() }
                    }
                }
            }
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val inset = SLIDER_INSET.toPx()
            val thickness = SLIDER_TRACK.toPx()
            val y = size.height / 2f
            val start = inset
            val end = size.width - inset
            val originFraction = from.coerceIn(0f, 1f)
            val originX = start + originFraction * (end - start)
            val x = start + shown * (end - start)
            drawLine(line, Offset(start, y), Offset(end, y), thickness, StrokeCap.Round)
            if (originFraction in 0.01f..0.99f) {
                val tickHalf = 4.dp.toPx()
                drawLine(line, Offset(originX, y - tickHalf), Offset(originX, y + tickHalf), 1.5.dp.toPx(), StrokeCap.Round)
            }
            if (!enabled) return@Canvas
            drawLine(colour, Offset(minOf(originX, x), y), Offset(maxOf(originX, x), y), thickness, StrokeCap.Round)
            val rest = SLIDER_REST_RADIUS.toPx()
            val radius = rest + (inset - rest) * emphasis
            if (emphasis > 0f) {
                drawCircle(colour.copy(alpha = 0.16f * emphasis), radius + 4.dp.toPx() * emphasis, Offset(x, y))
            }
            drawCircle(colour, radius, Offset(x, y))
        }
    }
}

/**
 * One press, followed wherever the mouse goes until the button comes up, well
 * off the control included: the seek bar's drag, and the rating stars'.
 *
 * [at] turns the pointer's x into the control's own value; [onMove] gets the
 * value under the press and then each time it changes. A cancelled gesture
 * sets nothing; only a real release reaches [onRelease], and a click with no
 * movement is a release too. [onEnd] runs last either way. A press of the
 * secondary button alone is left for the right-click menu.
 */
internal suspend fun PointerInputScope.followPress(
    at: (Float) -> Float,
    onMove: (Float) -> Unit,
    onRelease: (Float) -> Unit,
    onEnd: () -> Unit
) = awaitEachGesture {
    val down = awaitFirstDown(requireUnconsumed = false)
    val buttons = currentEvent.buttons
    if (buttons.isSecondaryPressed && !buttons.isPrimaryPressed) return@awaitEachGesture
    down.consume()
    var last = at(down.position.x)
    onMove(last)
    var released = false
    try {
        while (true) {
            val event = awaitPointerEvent()
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            if (!change.pressed) {
                change.consume()
                released = true
                break
            }
            val next = at(change.position.x)
            if (next != last) {
                last = next
                onMove(next)
            }
            change.consume()
        }
    } finally {
        if (released) onRelease(last)
        onEnd()
    }
}

/** The largest the ball gets, and so how far the travel is kept from the edges. */
private val SLIDER_INSET = 6.dp
private val SLIDER_TRACK = 4.dp
private val SLIDER_REST_RADIUS = 4.5.dp
private const val SLIDER_CATCH_UP = 0.025f
private const val SLIDER_HOLD_MS = 900L

/** A hover's fill, easing in and out rather than snapping. */
@Composable
internal fun hoverFill(on: Boolean): Color =
    animateColorAsState(if (on) Palette.Hover else Color.Transparent, Motion.quick(), label = "hover").value

private val PILL_SHAPE = RoundedCornerShape(50)
private val CHIP_SHAPE = RoundedCornerShape(9.dp)
private val PANEL_GLASS_SHAPE = RoundedCornerShape(16.dp)
private val PANEL_SOLID_SHAPE = RoundedCornerShape(12.dp)
private val THIN_PROGRESS_SHAPE = RoundedCornerShape(2.dp)
private val GLASS_CHIP_SHEEN = Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.24f), Color.Transparent))
private val SOLID_CHIP_SHEEN_ENABLED = Brush.verticalGradient(0f to Color.White.copy(alpha = 0.14f), 0.55f to Color.Transparent)
private val SOLID_CHIP_SHEEN_DISABLED = Brush.verticalGradient(0f to Color.White.copy(alpha = 0.04f), 0.55f to Color.Transparent)
private val PANEL_SHEEN_LIGHT = Brush.verticalGradient(0f to Color.White.copy(alpha = 0.55f), 0.35f to Color.Transparent)
private val PANEL_SHEEN_DARK = Brush.verticalGradient(0f to Color.White.copy(alpha = 0.055f), 0.35f to Color.Transparent)
