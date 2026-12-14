package com.exo.musicplayer.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import com.exo.musicplayer.ui.theme.FrostedFieldBox
import com.exo.musicplayer.ui.theme.LocalUiTokens
import com.exo.musicplayer.ui.theme.RefIconCircle
import com.exo.musicplayer.ui.theme.RefPrimaryButton
import com.exo.musicplayer.ui.theme.RefSecondaryButton
import com.exo.musicplayer.ui.theme.glassTextFieldColors
import com.exo.musicplayer.ui.theme.refCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.exo.musicplayer.data.theme.ThemeSpecs
import com.exo.musicplayer.ui.theme.AppPalette
import com.exo.musicplayer.ui.theme.LocalBackdrop
import com.exo.musicplayer.ui.theme.ThemeState

private enum class ColourField(val label: String, val note: String) {
    PRIMARY("Primary", "Highlights, sliders, the playing track. The app takes its hue."),
    SECONDARY("Secondary", "Soft accents and meters."),
    TERTIARY("Tertiary", "Selected rows and chosen options."),
    BUTTON("Buttons", "The fill of the main buttons."),
    BACKGROUND("Background effect", "Stars, aurora and the rest. Works with every theme."),
    LYRICS_ACTIVE("Lyrics: current line", "The line being sung. Works with every theme."),
    LYRICS_INACTIVE("Lyrics: other lines", "Every other line. Works with every theme.")
}

/**
 * Full-screen colour editor matching desktop's ThemeEditor: pick any of the
 * 7 colour roles, drag the saturation/brightness pad or hue bar, or type a
 * hex colour. Editing any of the first four switches immediately to Custom.
 */
@Composable
fun ThemeEditorScreen(
    theme: ThemeState,
    onCustomTheme: (primary: Int, secondary: Int, tertiary: Int, button: Int) -> Unit,
    onBackdropColor: (Int?) -> Unit,
    onLyricsActive: (Int?) -> Unit,
    onLyricsInactive: (Int?) -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val backdropColor = LocalBackdrop.current?.color ?: scheme.primary

    var draftPrimary by remember {
        mutableStateOf(if (theme.palette == AppPalette.CUSTOM) theme.customPrimary else scheme.primary.toArgb())
    }
    var draftSecondary by remember {
        mutableStateOf(if (theme.palette == AppPalette.CUSTOM) theme.customSecondary else scheme.secondary.toArgb())
    }
    var draftTertiary by remember {
        mutableStateOf(if (theme.palette == AppPalette.CUSTOM) theme.customTertiary else scheme.secondaryContainer.toArgb())
    }
    var draftButton by remember {
        mutableStateOf(if (theme.palette == AppPalette.CUSTOM) theme.customButton else scheme.primaryContainer.toArgb())
    }
    var field by rememberSaveable { mutableStateOf(ColourField.PRIMARY) }

    fun colourOf(f: ColourField): Int = when (f) {
        ColourField.PRIMARY -> draftPrimary
        ColourField.SECONDARY -> draftSecondary
        ColourField.TERTIARY -> draftTertiary
        ColourField.BUTTON -> draftButton
        ColourField.BACKGROUND -> theme.backdropColor ?: backdropColor.toArgb()
        ColourField.LYRICS_ACTIVE -> theme.lyricsActive ?: scheme.primary.toArgb()
        ColourField.LYRICS_INACTIVE -> theme.lyricsInactive ?: scheme.onSurfaceVariant.toArgb()
    }

    fun apply(f: ColourField, argb: Int) {
        when (f) {
            ColourField.BACKGROUND -> {
                onBackdropColor(argb)
                return
            }
            ColourField.LYRICS_ACTIVE -> {
                onLyricsActive(argb)
                return
            }
            ColourField.LYRICS_INACTIVE -> {
                onLyricsInactive(argb)
                return
            }
            ColourField.PRIMARY -> draftPrimary = argb
            ColourField.SECONDARY -> draftSecondary = argb
            ColourField.TERTIARY -> draftTertiary = argb
            ColourField.BUTTON -> draftButton = argb
        }
        onCustomTheme(draftPrimary, draftSecondary, draftTertiary, draftButton)
    }

    val tokens = LocalUiTokens.current
    Column(
        modifier
            .fillMaxSize()
            .background(tokens.canvas)
            .verticalScroll(rememberScrollState())
            .padding(bottom = 28.dp)
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RefIconCircle(
                icon = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "Back",
                onClick = onDone,
                size = 34.dp
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text = "Colours",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = tokens.textPrimary,
                modifier = Modifier.weight(1f)
            )
            RefPrimaryButton(label = "Done", height = 36.dp, onClick = onDone)
        }

        Text(
            text = "Changing any of the first four switches to the Custom theme, and it shows at once. " +
                "The background effect and lyric colours work with every theme.",
            style = MaterialTheme.typography.bodySmall,
            color = tokens.textTertiary,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
        )

        Spacer(Modifier.height(8.dp))

        // Live HSV pad + Hue bar + Hex input for the currently selected role
        HsvPickerSection(
            field = field,
            argb = colourOf(field),
            onChange = { apply(field, it) },
            modifier = Modifier.padding(horizontal = 20.dp)
        )

        Spacer(Modifier.height(16.dp))

        // Selectable colour roles
        Column(
            Modifier.padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            ColourField.entries.forEach { f ->
                val selected = f == field
                val swatch = Color(colourOf(f))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .refCard(
                            shape = RoundedCornerShape(14.dp),
                            bg = if (selected) tokens.accentSoft else tokens.elevated,
                            border = if (selected) tokens.accent else tokens.hairline
                        )
                        .clickable { field = f }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier
                            .size(28.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(swatch)
                            .border(1.dp, tokens.hairlineStrong, RoundedCornerShape(8.dp))
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = f.label,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            color = tokens.textPrimary
                        )
                        Text(
                            text = f.note,
                            style = MaterialTheme.typography.bodySmall,
                            color = tokens.textTertiary
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))

        // Quick resets matching desktop's two reset buttons
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            RefSecondaryButton(
                label = "Reset background",
                onClick = { onBackdropColor(null) },
                modifier = Modifier.weight(1f)
            )
            RefSecondaryButton(
                label = "Reset lyrics",
                onClick = {
                    onLyricsActive(null)
                    onLyricsInactive(null)
                },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun HsvPickerSection(
    field: ColourField,
    argb: Int,
    onChange: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val emit by rememberUpdatedState(onChange)
    val start = remember(field) { ThemeSpecs.rgbToHsv(argb) }
    var hue by remember(field) { mutableFloatStateOf(start[0]) }
    var saturation by remember(field) { mutableFloatStateOf(start[1]) }
    var brightness by remember(field) { mutableFloatStateOf(start[2]) }
    var hexText by remember(field, argb) { mutableStateOf(ThemeSpecs.formatHex(argb)) }

    fun send() {
        val next = ThemeSpecs.hsvToArgb(hue, saturation, brightness)
        hexText = ThemeSpecs.formatHex(next)
        emit(next)
    }

    fun pickSquare(at: Offset, width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        saturation = (at.x / width).coerceIn(0f, 1f)
        brightness = 1f - (at.y / height).coerceIn(0f, 1f)
        send()
    }

    fun pickHue(at: Offset, width: Int) {
        if (width <= 0) return
        hue = ((at.x / width).coerceIn(0f, 0.999f)) * 360f
        send()
    }

    Column(modifier) {
        Text(
            text = field.label,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(8.dp))

        // Saturation / Brightness pad
        Box(
            Modifier
                .fillMaxWidth()
                .height(200.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(
                    Brush.horizontalGradient(
                        listOf(Color.White, Color(ThemeSpecs.hsvToArgb(hue, 1f, 1f)))
                    )
                )
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
                .pointerInput(field) {
                    detectTapGestures { pickSquare(it, size.width, size.height) }
                }
                .pointerInput(field) {
                    detectDragGestures(
                        onDragStart = { pickSquare(it, size.width, size.height) }
                    ) { change, _ ->
                        change.consume()
                        pickSquare(change.position, size.width, size.height)
                    }
                }
                .drawBehind {
                    val at = Offset(saturation * size.width, (1f - brightness) * size.height)
                    drawCircle(Color.Black.copy(alpha = 0.55f), 10.dp.toPx(), at, style = Stroke(3.dp.toPx()))
                    drawCircle(Color.White, 10.dp.toPx(), at, style = Stroke(2.dp.toPx()))
                }
        )

        Spacer(Modifier.height(10.dp))

        // Hue rainbow bar with generous 48dp touch height
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .pointerInput(field) {
                    detectTapGestures { pickHue(it, size.width) }
                }
                .pointerInput(field) {
                    detectDragGestures(
                        onDragStart = { pickHue(it, size.width) }
                    ) { change, _ ->
                        change.consume()
                        pickHue(change.position, size.width)
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            val rainbow = remember {
                List(7) { Color(ThemeSpecs.hsvToArgb(it * 60f, 1f, 1f)) }
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(24.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Brush.horizontalGradient(rainbow))
                    .drawBehind {
                        val x = (hue / 360f).coerceIn(0f, 1f) * size.width
                        drawCircle(
                            Color.Black.copy(alpha = 0.45f),
                            10.dp.toPx(),
                            Offset(x, size.height / 2f),
                            style = Stroke(3.dp.toPx())
                        )
                        drawCircle(
                            Color.White,
                            10.dp.toPx(),
                            Offset(x, size.height / 2f),
                            style = Stroke(2.dp.toPx())
                        )
                    }
            )
        }

        Spacer(Modifier.height(8.dp))

        // Live swatch + hex field
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(argb))
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp))
            )
            Spacer(Modifier.width(12.dp))
            FrostedFieldBox(
                modifier = Modifier.width(170.dp),
                shape = MaterialTheme.shapes.medium
            ) {
                OutlinedTextField(
                    value = hexText,
                    onValueChange = { typed ->
                        hexText = typed
                        ThemeSpecs.parseHex(typed)?.let { parsed ->
                            val hsv = ThemeSpecs.rgbToHsv(parsed)
                            hue = hsv[0]
                            saturation = hsv[1]
                            brightness = hsv[2]
                            emit(parsed)
                        }
                    },
                    label = { Text("Hex colour") },
                    placeholder = { Text("#RRGGBB") },
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium,
                    colors = glassTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}
