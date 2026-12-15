package com.exo.musicplayer.ui.theme

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Obsidian-first surface, ink, hairline, and button tokens derived from the
 * active [ColorScheme] and mode so every screen shares one cohesive visual system.
 */
@Stable
data class UiTokens(
    val isDark: Boolean,
    val canvas: Color,
    val surface: Color,
    val elevated: Color,
    val panel: Color,
    val sheetBg: Color,
    val groupedCardBg: Color,
    val hairline: Color,
    val hairlineStrong: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val accent: Color,
    val accentSoft: Color,
    val btnPrimaryBg: Color,
    val btnPrimaryText: Color,
    val glassPillBg: Color,
    val glassCircleBg: Color
)

val LocalUiTokens = staticCompositionLocalOf {
    UiTokens(
        isDark = true,
        canvas = Color(0xFF000000),
        surface = Color(0xFF0B0B0D),
        elevated = Color(0xFF17171A),
        panel = Color(0xFF1F1F23),
        sheetBg = Color(0xF2121214),
        groupedCardBg = Color.White.copy(alpha = 0.07f),
        hairline = Color.White.copy(alpha = 0.08f),
        hairlineStrong = Color.White.copy(alpha = 0.16f),
        textPrimary = Color.White,
        textSecondary = Color.White.copy(alpha = 0.70f),
        textTertiary = Color.White.copy(alpha = 0.50f),
        accent = Color(0xFFFF2D46),
        accentSoft = Color(0x26FF2D46),
        btnPrimaryBg = Color(0xFFF4F4F4),
        btnPrimaryText = Color(0xFF000000),
        glassPillBg = Color.Black.copy(alpha = 0.48f),
        glassCircleBg = Color.White.copy(alpha = 0.08f)
    )
}

internal fun uiTokensFrom(scheme: ColorScheme, isDark: Boolean): UiTokens {
    val isObsidianDark = isDark && scheme.background == Color(0xFF000000)
    val canvas = scheme.background
    val surface = if (isObsidianDark) Color(0xFF0B0B0D) else scheme.surfaceContainerLow
    val elevated = if (isObsidianDark) Color(0xFF17171A) else scheme.surfaceContainer
    val panel = if (isObsidianDark) Color(0xFF1F1F23) else scheme.surfaceContainerHigh
    return UiTokens(
        isDark = isDark,
        canvas = canvas,
        surface = surface,
        elevated = elevated,
        panel = panel,
        sheetBg = if (isDark) Color(0xF2121214) else Color(0xF5F5F5F7),
        groupedCardBg = if (isDark) Color.White.copy(alpha = 0.07f) else Color.White.copy(alpha = 0.82f),
        hairline = if (isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.06f),
        hairlineStrong = if (isDark) Color.White.copy(alpha = 0.16f) else Color.Black.copy(alpha = 0.14f),
        textPrimary = scheme.onSurface,
        textSecondary = scheme.onSurface.copy(alpha = if (isDark) 0.70f else 0.65f),
        textTertiary = scheme.onSurface.copy(alpha = if (isDark) 0.50f else 0.48f),
        accent = scheme.primary,
        accentSoft = scheme.primary.copy(alpha = if (isDark) 0.15f else 0.11f),
        btnPrimaryBg = if (isDark) Color(0xFFF4F4F4) else Color(0xFF18181B),
        btnPrimaryText = if (isDark) Color(0xFF000000) else Color(0xFFFFFFFF),
        glassPillBg = Color.Black.copy(alpha = 0.48f),
        glassCircleBg = if (isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.06f)
    )
}

/** Flat elevated surface with a razor-thin hairline border matching the reference cards. */
fun Modifier.refCard(
    shape: Shape = RoundedCornerShape(16.dp),
    bg: Color? = null,
    border: Color? = null
): Modifier = composed {
    val tokens = LocalUiTokens.current
    val fill = bg ?: tokens.elevated
    val stroke = border ?: tokens.hairline
    this
        .clip(shape)
        .background(fill, shape)
        .border(0.75.dp, stroke, shape)
}

@Composable
fun RefPrimaryButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    height: Dp = 42.dp,
    shape: Shape = RoundedCornerShape(10.dp),
    enabled: Boolean = true
) {
    val tokens = LocalUiTokens.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed && enabled) 0.97f else 1f, tween(100), label = "btnScale")
    val bg = if (enabled) tokens.btnPrimaryBg else tokens.btnPrimaryBg.copy(alpha = 0.35f)
    val fg = if (enabled) tokens.btnPrimaryText else tokens.btnPrimaryText.copy(alpha = 0.55f)
    Row(
        modifier = modifier
            .height(height)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .background(bg, shape)
            .clickable(
                enabled = enabled,
                interactionSource = interaction,
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(7.dp))
        }
        Text(
            text = label,
            color = fg,
            style = MaterialTheme.typography.labelLarge.copy(
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun RefSecondaryButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    height: Dp = 42.dp,
    shape: Shape = RoundedCornerShape(10.dp),
    enabled: Boolean = true
) {
    val tokens = LocalUiTokens.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed && enabled) 0.97f else 1f, tween(100), label = "secBtnScale")
    val fg = if (enabled) tokens.textPrimary else tokens.textTertiary
    Row(
        modifier = modifier
            .height(height)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .background(tokens.elevated, shape)
            .border(0.75.dp, tokens.hairline, shape)
            .clickable(
                enabled = enabled,
                interactionSource = interaction,
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(7.dp))
        }
        Text(
            text = label,
            color = fg,
            style = MaterialTheme.typography.labelLarge.copy(
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun RefPillChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null
) {
    val tokens = LocalUiTokens.current
    val bg = if (selected) tokens.btnPrimaryBg else tokens.glassCircleBg
    val fg = if (selected) tokens.btnPrimaryText else tokens.textSecondary
    Row(
        modifier = modifier
            .height(34.dp)
            .clip(CircleShape)
            .background(bg, CircleShape)
            .then(
                if (!selected) Modifier.border(0.6.dp, tokens.hairline, CircleShape)
                else Modifier
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text = label,
            color = fg,
            style = MaterialTheme.typography.labelLarge.copy(
                fontSize = 13.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
            ),
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
fun RefIconCircle(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 36.dp,
    iconSize: Dp = 19.dp,
    active: Boolean = false,
    enabled: Boolean = true,
    tint: Color? = null,
    backgroundColor: Color? = null
) {
    val tokens = LocalUiTokens.current
    val bg = backgroundColor ?: if (active) tokens.accentSoft else tokens.glassCircleBg
    val fg = tint ?: if (active) tokens.accent else tokens.textPrimary
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(bg, CircleShape)
            .border(0.6.dp, if (active) tokens.accent.copy(alpha = 0.35f) else tokens.hairline, CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (enabled) fg else fg.copy(alpha = 0.38f),
            modifier = Modifier.size(iconSize)
        )
    }
}

/** Dark translucent pill used over artwork (Full-Screen Player header, detail pages). */
@Composable
fun RefGlassPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null
) {
    val tokens = LocalUiTokens.current
    val bg = if (selected) Color.White else tokens.glassPillBg
    val fg = if (selected) Color.Black else Color.White.copy(alpha = 0.90f)
    Row(
        modifier = modifier
            .height(32.dp)
            .clip(CircleShape)
            .background(bg, CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(5.dp))
        }
        Text(
            text = label,
            color = fg,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
fun RefSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector = Icons.Rounded.Search,
    onSearch: (() -> Unit)? = null,
    onClear: (() -> Unit)? = { onValueChange("") },
    onFocusChanged: ((Boolean) -> Unit)? = null,
    trailingExtra: (@Composable () -> Unit)? = null
) {
    val tokens = LocalUiTokens.current
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = modifier
            .height(44.dp)
            .clip(shape)
            .background(tokens.surface.copy(alpha = if (tokens.isDark) 0.45f else 0.75f), shape)
            .background(
                if (tokens.isDark) Color.White.copy(alpha = 0.11f) else Color.Black.copy(alpha = 0.065f),
                shape
            )
            .border(
                width = if (focused) 1.dp else 0.75.dp,
                color = if (focused) tokens.accent.copy(alpha = 0.55f) else tokens.hairlineStrong,
                shape = shape
            )
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = leadingIcon,
            contentDescription = null,
            tint = if (focused) tokens.accent else tokens.textSecondary,
            modifier = Modifier.size(19.dp)
        )
        Spacer(Modifier.width(10.dp))
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
            contentAlignment = Alignment.CenterStart
        ) {
            if (value.isEmpty()) {
                Text(
                    text = placeholder,
                    color = tokens.textSecondary.copy(alpha = 0.72f),
                    fontSize = 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                maxLines = 1,
                textStyle = TextStyle(
                    color = tokens.textPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Normal
                ),
                cursorBrush = SolidColor(tokens.accent),
                keyboardOptions = KeyboardOptions(
                    imeAction = if (onSearch != null) ImeAction.Search else ImeAction.Done
                ),
                keyboardActions = KeyboardActions(
                    onSearch = { onSearch?.invoke() },
                    onDone = { onSearch?.invoke() }
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { state ->
                        focused = state.isFocused
                        onFocusChanged?.invoke(state.isFocused)
                    }
            )
        }
        if (value.isNotEmpty() && onClear != null) {
            Spacer(Modifier.width(6.dp))
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(tokens.glassCircleBg, CircleShape)
                    .clickable(onClick = onClear),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Clear",
                    tint = tokens.textSecondary,
                    modifier = Modifier.size(15.dp)
                )
            }
        }
        if (trailingExtra != null) {
            Spacer(Modifier.width(6.dp))
            trailingExtra()
        }
    }
}

@Composable
fun RefGroupedSection(
    label: String?,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    val tokens = LocalUiTokens.current
    Column(modifier = modifier.fillMaxWidth()) {
        if (!label.isNullOrBlank()) {
            Text(
                text = label,
                color = tokens.textPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 2.dp, bottom = 8.dp)
            )
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(tokens.groupedCardBg, RoundedCornerShape(20.dp))
                .border(0.6.dp, tokens.hairline, RoundedCornerShape(20.dp))
                .padding(contentPadding),
            content = content
        )
    }
}

@Composable
fun RefSettingDivider(modifier: Modifier = Modifier) {
    val tokens = LocalUiTokens.current
    HorizontalDivider(
        modifier = modifier,
        thickness = 0.75.dp,
        color = tokens.hairline
    )
}

@Composable
fun RefEmptyState(
    icon: ImageVector,
    title: String,
    description: String? = null,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null
) {
    val tokens = LocalUiTokens.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(CircleShape)
                .background(tokens.elevated, CircleShape)
                .border(0.75.dp, tokens.hairline, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tokens.textSecondary,
                modifier = Modifier.size(28.dp)
            )
        }
        Text(
            text = title,
            color = tokens.textPrimary,
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center
        )
        if (!description.isNullOrBlank()) {
            Text(
                text = description,
                color = tokens.textTertiary,
                fontSize = 14.sp,
                lineHeight = 20.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.defaultMinSize(minHeight = 0.dp)
            )
        }
        if (action != null) {
            Spacer(Modifier.height(4.dp))
            action()
        }
    }
}
