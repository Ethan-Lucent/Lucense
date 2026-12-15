package com.exo.musicplayer.ui.settings

import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import com.exo.musicplayer.data.HomeGreetings
import com.exo.musicplayer.ui.common.LineSlider
import java.io.File
import java.time.LocalTime
import com.exo.musicplayer.ui.common.launchOrExplain
import com.exo.musicplayer.ui.theme.AppPalette
import com.exo.musicplayer.ui.theme.BackdropStyle
import com.exo.musicplayer.ui.theme.LocalUiTokens
import com.exo.musicplayer.ui.theme.ReactiveIntensity
import com.exo.musicplayer.ui.theme.ReactiveMode
import com.exo.musicplayer.ui.theme.RefGroupedSection
import com.exo.musicplayer.ui.theme.RefIconCircle
import com.exo.musicplayer.ui.theme.RefPillChip
import com.exo.musicplayer.ui.theme.RefPrimaryButton
import com.exo.musicplayer.ui.theme.RefSecondaryButton
import com.exo.musicplayer.ui.theme.RefSettingDivider
import com.exo.musicplayer.ui.theme.ThemeMode
import com.exo.musicplayer.ui.theme.ThemeState
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppearanceScreen(
    theme: ThemeState,
    onBack: () -> Unit,
    onPalette: (AppPalette) -> Unit,
    onMode: (ThemeMode) -> Unit,
    onDynamic: (Boolean) -> Unit,
    onCoverColours: (Boolean) -> Unit,
    onBackdrop: (BackdropStyle) -> Unit,
    onReactiveMode: (ReactiveMode) -> Unit,
    onReactiveIntensity: (ReactiveIntensity) -> Unit = {},
    onWallpaper: (Uri) -> Unit,
    onClearWallpaper: () -> Unit,
    onWallpaperDim: (Float) -> Unit,
    onLyricsActive: (Int?) -> Unit,
    onLyricsInactive: (Int?) -> Unit,
    onEditColours: () -> Unit = {},
    advancedMode: Boolean = false,
    userDisplayName: String = "",
    userAvatarFile: File? = null,
    userAvatarVersion: Long = 0L,
    onUserDisplayName: (String) -> Unit = {},
    onPickAvatar: (Uri) -> Unit = {},
    onClearAvatar: () -> Unit = {},
    onChristmasThemeEnabled: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val tokens = LocalUiTokens.current
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let(onWallpaper)
    }
    val avatarPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let(onPickAvatar)
    }
    var nameDraft by remember(userDisplayName) { mutableStateOf(userDisplayName) }
    LazyColumn(
        modifier
            .fillMaxSize()
            .background(tokens.canvas)
    ) {
        item {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 16.dp, top = 12.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RefIconCircle(
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back",
                    onClick = onBack,
                    size = 36.dp
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    text = "Appearance",
                    color = tokens.textPrimary,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.5).sp
                )
            }
        }

        item { SectionLabel("Profile") }
        item {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(CircleShape)
                            .background(tokens.accentSoft)
                            .border(1.dp, tokens.hairlineStrong, CircleShape)
                            .clickable { avatarPicker.launchOrExplain("image/*", context) },
                        contentAlignment = Alignment.Center
                    ) {
                        if (userAvatarVersion > 0L && userAvatarFile != null) {
                            val req = remember(userAvatarFile, userAvatarVersion) {
                                ImageRequest.Builder(context)
                                    .data(userAvatarFile)
                                    .memoryCacheKey("avatar-$userAvatarVersion")
                                    .diskCachePolicy(CachePolicy.DISABLED)
                                    .build()
                            }
                            AsyncImage(
                                model = req,
                                contentDescription = "Profile photo",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize().clip(CircleShape)
                            )
                        } else {
                            val initial = nameDraft.trim().firstOrNull()?.uppercaseChar()
                            if (initial != null) {
                                Text(
                                    initial.toString(),
                                    color = tokens.accent,
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            } else {
                                Icon(
                                    Icons.Rounded.Person,
                                    contentDescription = "Profile",
                                    tint = tokens.accent,
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                        }
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            HomeGreetings.timeOfDayGreeting(LocalTime.now().hour, nameDraft),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = tokens.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(4.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            RefSecondaryButton(
                                label = if (userAvatarVersion > 0L) "Change photo" else "Add photo",
                                onClick = { avatarPicker.launchOrExplain("image/*", context) },
                                height = 34.dp
                            )
                            if (userAvatarVersion > 0L) {
                                TextButton(onClick = onClearAvatar) {
                                    Text("Remove", color = tokens.textSecondary)
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = nameDraft,
                        onValueChange = { if (it.length <= 48) nameDraft = it },
                        singleLine = true,
                        label = { Text("Your name") },
                        placeholder = { Text("Shown on Home") },
                        modifier = Modifier.weight(1f)
                    )
                    RefPrimaryButton(
                        label = "Save",
                        onClick = { onUserDisplayName(nameDraft) },
                        height = 42.dp
                    )
                }
            }
        }

        item { SectionLabel("Theme mode") }
        item {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ThemeMode.entries.forEach { mode ->
                    RefPillChip(
                        label = mode.label,
                        selected = theme.mode == mode,
                        onClick = { onMode(mode) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        item { SectionLabel("Lucense palettes") }
        items(AppPalette.entries.filter { it.showInPicker && !it.publishedFamily }.chunked(2)) { pair ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                pair.forEach { palette ->
                    PaletteCard(
                        palette = palette,
                        selected = theme.effectivePalette == palette && !theme.dynamicColor,
                        dark = theme.resolvedDark(),
                        onClick = { onPalette(palette) },
                        modifier = Modifier.weight(1f)
                    )
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }

        item { SectionLabel("Published schemes") }
        items(AppPalette.entries.filter { it.showInPicker && it.publishedFamily }.chunked(2)) { pair ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                pair.forEach { palette ->
                    PaletteCard(
                        palette = palette,
                        selected = theme.effectivePalette == palette && !theme.dynamicColor,
                        dark = theme.resolvedDark(),
                        onClick = { onPalette(palette) },
                        modifier = Modifier.weight(1f)
                    )
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }

        if (advancedRowShown(advancedMode, theme.hasCustomColours)) {
            item {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RefSecondaryButton(label = "Edit colours", onClick = onEditColours, height = 38.dp)
                    if (theme.palette == AppPalette.CUSTOM && !theme.dynamicColor) {
                        Text(
                            "Custom theme active",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = tokens.accent
                        )
                    }
                }
            }
        }

        item {
            Spacer(Modifier.height(12.dp))
            RefGroupedSection(label = null, modifier = Modifier.padding(horizontal = 16.dp)) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    ToggleRow(
                        title = "Use wallpaper colours",
                        subtitle = "Material You dynamic palette",
                        checked = theme.dynamicColor,
                        onCheckedChange = onDynamic
                    )
                    RefSettingDivider()
                }
                ToggleRow(
                    title = "Colours from the cover",
                    subtitle = "Follows the artwork of the playing song",
                    checked = theme.coverColours,
                    onCheckedChange = onCoverColours
                )
                RefSettingDivider()
                ToggleRow(
                    title = "Seasonal Christmas theme",
                    subtitle = if (HomeGreetings.isChristmasSeason()) {
                        "Festive evergreen & crimson active for the season — turn off to use your chosen theme"
                    } else {
                        "Automatically activates in December and turns itself off after the holidays"
                    },
                    checked = theme.christmasThemeEnabled,
                    onCheckedChange = onChristmasThemeEnabled
                )
            }
        }

        item { SectionLabel("Background") }
        item {
            Column(Modifier.padding(horizontal = 16.dp)) {
                Text(
                    theme.backdrop.note,
                    fontSize = 13.sp,
                    color = tokens.textTertiary
                )
                Spacer(Modifier.height(10.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    BackdropStyle.entries.forEach { style ->
                        RefPillChip(
                            label = style.label,
                            selected = theme.backdrop == style,
                            onClick = { onBackdrop(style) }
                        )
                    }
                }
                if (theme.backdrop == BackdropStyle.REACTIVE) {
                    Spacer(Modifier.height(10.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ReactiveMode.entries.forEach { mode ->
                            RefPillChip(
                                label = mode.label,
                                selected = theme.reactiveMode == mode,
                                onClick = { onReactiveMode(mode) }
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ReactiveIntensity.entries.forEach { level ->
                            RefPillChip(
                                label = level.label,
                                selected = theme.reactiveIntensity == level,
                                onClick = { onReactiveIntensity(level) }
                            )
                        }
                    }
                }
            }
        }

        item { SectionLabel("Wallpaper") }
        item {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    RefPrimaryButton(
                        label = if (theme.wallpaper == 0L) "Choose picture" else "Change picture",
                        onClick = { picker.launchOrExplain("image/*", context) },
                        height = 38.dp
                    )
                    if (theme.wallpaper != 0L) {
                        RefSecondaryButton(label = "Remove", onClick = onClearWallpaper, height = 38.dp)
                    }
                }
                if (theme.wallpaper != 0L && advancedRowShown(advancedMode, kotlin.math.abs(theme.wallpaperDim - 0.55f) > 0.01f)) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "Dim ${(theme.wallpaperDim * 100).roundToInt()}%",
                        fontSize = 14.sp,
                        color = tokens.textPrimary
                    )
                    LineSlider(
                        value = theme.wallpaperDim,
                        onValueChange = onWallpaperDim,
                        valueRange = 0f..0.9f,
                        description = "Wallpaper dim"
                    )
                }
            }
        }

        item { SectionLabel("Lyrics") }
        item {
            ColourChoiceRow(
                title = "Current line",
                selected = theme.lyricsActive,
                themeColour = tokens.accent,
                onPick = onLyricsActive
            )
            ColourChoiceRow(
                title = "Other lines",
                selected = theme.lyricsInactive,
                themeColour = tokens.textTertiary,
                onPick = onLyricsInactive
            )
        }

        item { Spacer(Modifier.height(28.dp)) }
    }
}

private val LYRIC_COLOURS = listOf(
    0xFFFFFFFF, 0xFFE6E1F0, 0xFF9A96A6, 0xFFFFD166, 0xFFFF8A80,
    0xFFFF8FC7, 0xFFB99BFF, 0xFF7ACBFF, 0xFF7EE8B5
).map { it.toInt() }

@Composable
private fun ColourChoiceRow(title: String, selected: Int?, themeColour: Color, onPick: (Int?) -> Unit) {
    val tokens = LocalUiTokens.current
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Text(title, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = tokens.textPrimary)
        Spacer(Modifier.height(8.dp))
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ColourDot(themeColour, selected == null, "Theme") { onPick(null) }
            LYRIC_COLOURS.forEach { argb -> ColourDot(Color(argb), selected == argb, null) { onPick(argb) } }
        }
    }
}

@Composable
private fun ColourDot(colour: Color, selected: Boolean, label: String?, onClick: () -> Unit) {
    val tokens = LocalUiTokens.current
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(colour)
                .border(
                    width = if (selected) 2.dp else 0.75.dp,
                    color = if (selected) tokens.textPrimary else tokens.hairlineStrong,
                    shape = CircleShape
                )
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            if (selected) {
                Icon(
                    Icons.Rounded.Check,
                    contentDescription = "Selected",
                    tint = if (colour.luminance() > 0.5f) Color.Black else Color.White,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        if (label != null) {
            Spacer(Modifier.height(4.dp))
            Text(label, fontSize = 11.sp, color = tokens.textTertiary)
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    val tokens = LocalUiTokens.current
    Text(
        text = text,
        fontSize = 14.sp,
        fontWeight = FontWeight.SemiBold,
        color = tokens.textPrimary,
        modifier = Modifier.padding(start = 18.dp, end = 16.dp, top = 22.dp, bottom = 8.dp)
    )
}

@Composable
private fun PaletteCard(
    palette: AppPalette,
    selected: Boolean,
    dark: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalUiTokens.current
    val scheme = if (dark) palette.dark else palette.light
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = modifier
            .clip(shape)
            .background(scheme.background, shape)
            .border(
                width = if (selected) 2.dp else 0.75.dp,
                color = if (selected) scheme.primary else tokens.hairline,
                shape = shape
            )
            .clickable(onClick = onClick)
            .padding(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(22.dp).clip(CircleShape).background(scheme.primary))
            Spacer(Modifier.width(6.dp))
            Box(Modifier.size(16.dp).clip(CircleShape).background(scheme.surfaceVariant))
            Spacer(Modifier.weight(1f))
            if (selected) {
                Icon(Icons.Rounded.Check, contentDescription = "Selected", tint = scheme.primary, modifier = Modifier.size(18.dp))
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = palette.label,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = scheme.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val tokens = LocalUiTokens.current
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.5.sp, fontWeight = FontWeight.Medium, color = tokens.textPrimary)
            Text(subtitle, fontSize = 13.sp, color = tokens.textTertiary)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun ThemeState.resolvedDark(): Boolean = when (mode) {
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
    ThemeMode.SYSTEM -> androidx.compose.foundation.isSystemInDarkTheme()
}
