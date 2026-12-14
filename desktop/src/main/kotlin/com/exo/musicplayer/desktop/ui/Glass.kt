package com.exo.musicplayer.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas as GraphicsCanvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageFilter
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.RuntimeEffect
import org.jetbrains.skia.RuntimeShaderBuilder
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.Surface
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * Liquid glass: the window as panes of frosted glass floating over a soft
 * field of the theme's colours, after the look Apple calls Liquid Glass.
 *
 * Each pane frosts what is behind it - the colour field, or the wallpaper -
 * and tints it with the theme, so the colours glow through without getting
 * in the way of the text. Its edge catches the light at the top left, a sheen
 * runs along its top, and a soft shadow lifts it off the background. Inside a
 * pane, panels, buttons and fields are thinner glass: see-through, with the
 * same lit edge, and rounder than the solid look.
 *
 * Instead of running a full-resolution per-pane offscreen RenderEffect blur on
 * every repaint (which covered the window three to four times over and stalled
 * Windows machines on every scroll, hover or animation tick), the window shares
 * one [GlassBackdrop]:
 * - Over the drifting [ColourField], the four radial lights are already soft at
 *   full-window radius, so panes composite directly over them with tint, frost
 *   grain, top sheen and lit edge — zero blur passes and zero offscreen layers.
 * - Over a static [Wallpaper], the cropped, dimmed picture is blurred once at a
 *   reduced resolution into a cached [ImageBitmap] (rebuilt only when the
 *   wallpaper, dim, base colour, blur radius or window size changes). Each pane
 *   blits only its own aligned slice of that cached bitmap.
 */
object Glass {
    /** Whether the window is drawn as glass; set from the setting. */
    var on by mutableStateOf(false)

    /**
     * How see-through the panes are, 0 to 1; set from the setting. Half is the
     * look glass has always had. Below it, the pane's own colour covers more of
     * what is behind, until it is all but solid; above it, there is less of that
     * colour and less frost, until the wallpaper shows nearly as it is.
     */
    var seeThrough by mutableFloatStateOf(SEE_THROUGH_DEFAULT)

    /** Whether the glow behind the glass drifts through several hues; off, it stays close to the theme's colour. Set from the setting. */
    var colourful by mutableStateOf(false)

    /**
     * Scoped Hybrid Liquid Glass: enables an optical SkSL refraction lens
     * (curved bevel bending + subtle chromatic dispersion + Fresnel specular rim)
     * strictly on small floating controls (Transport Bar, active segmented pill),
     * sampling the already-cached low-res backdrop without extra blur passes.
     */
    var refractiveLens by mutableStateOf(true)

    const val SEE_THROUGH_DEFAULT = 0.5f

    /** A pane's tint at [seeThrough], for one designed as [alpha] at the default. */
    fun tint(alpha: Float, seeThrough: Float = this.seeThrough): Float {
        val at = seeThrough.coerceIn(0f, 1f)
        return if (at <= SEE_THROUGH_DEFAULT) {
            between(SOLID, alpha, at / SEE_THROUGH_DEFAULT)
        } else {
            between(alpha, alpha * CLEAREST, (at - SEE_THROUGH_DEFAULT) / (1f - SEE_THROUGH_DEFAULT))
        }
    }

    /** The frost at [seeThrough]: as designed up to the default, thinning as the glass clears. */
    fun blur(seeThrough: Float = this.seeThrough): Dp {
        val at = seeThrough.coerceIn(0f, 1f)
        if (at <= SEE_THROUGH_DEFAULT) return BLUR
        return between(BLUR.value, CLEAR_BLUR.value, (at - SEE_THROUGH_DEFAULT) / (1f - SEE_THROUGH_DEFAULT)).dp
    }

    /** As solid as a pane gets: the same as glass with nothing behind it to blur. */
    private const val SOLID = 0.92f

    /** The share of its tint the clearest pane keeps: a breath of the theme. */
    private const val CLEAREST = 0.12f

    private val BLUR = 36.dp
    private val CLEAR_BLUR = 12.dp

    private fun between(from: Float, to: Float, fraction: Float): Float = from + (to - from) * fraction

    /** Corners of the big panes. */
    val PANE = 20.dp

    /** The gap between panes, and round the edge of the window. */
    val GAP = 10.dp
}

/**
 * Shared backdrop state for the liquid-glass panes inside one window.
 *
 * Holds the window's bounds and caches one downscaled blurred copy of the
 * wallpaper (when one is set), so every pane blits its own slice without
 * running a per-pane blur or offscreen layer on each repaint.
 */
class GlassBackdrop {
    internal var wallpaper by mutableStateOf<ImageBitmap?>(null)
        private set
    internal var wallpaperDim by mutableFloatStateOf(0f)
        private set
    internal var rootPosition by mutableStateOf(Offset.Zero)
        private set
    internal var rootSize by mutableStateOf(IntSize.Zero)
        private set

    private val blurredWallpaper = BlurredWallpaperCache()

    /** Latest low-res drifting glow bitmap from [GlowCache] (reused with zero extra VRAM). */
    internal var glowBitmap: ImageBitmap? = null
        private set
    internal var glowTick by mutableStateOf(0)
        private set

    // Cached Skia Shader for the active low-res backdrop (either blurred wallpaper or glow),
    // rebuilt only when the source ImageBitmap or glow tick changes.
    private var cachedLensSource: ImageBitmap? = null
    private var cachedLensTick: Int = -1
    private var cachedLensImage: Image? = null
    private var cachedLensShader: org.jetbrains.skia.Shader? = null

    internal fun update(wallpaper: ImageBitmap?, dim: Float) {
        if (this.wallpaper !== wallpaper) {
            this.wallpaper = wallpaper
            // Release all cached cropped/blurred/tinted bitmaps immediately when wallpaper is removed.
            if (wallpaper == null) blurredWallpaper.clear()
            releaseLensShader()
        }
        if (this.wallpaperDim != dim) this.wallpaperDim = dim
    }

    internal fun updateGlow(bitmap: ImageBitmap) {
        glowBitmap = bitmap
        glowTick++
    }

    internal fun updateBounds(position: Offset, size: IntSize) {
        if (rootPosition != position) rootPosition = position
        if (rootSize != size) rootSize = size
    }

    internal fun blurredWallpaper(
        base: Color,
        blurRadiusPx: Float,
        width: Int,
        height: Int,
        tint: Color
    ): ImageBitmap? {
        val wp = wallpaper ?: return null
        return blurredWallpaper.getTinted(wp, wallpaperDim * 0.6f, base, blurRadiusPx, width, height, tint)
    }

    /**
     * Returns a cached Skia [org.jetbrains.skia.Shader] and pixel size for the active
     * low-res backdrop (pre-blurred wallpaper or 320 px glow) so floating lens controls
     * can refract it with zero extra offscreen render passes.
     */
    internal fun lensBackdropShader(
        base: Color,
        blurRadiusPx: Float,
        width: Int,
        height: Int
    ): Pair<org.jetbrains.skia.Shader, IntSize>? {
        val wp = wallpaper
        val (source, tick) = if (wp != null) {
            blurredWallpaper.get(wp, wallpaperDim * 0.6f, base, blurRadiusPx, width, height) to -1
        } else {
            val g = glowBitmap ?: return null
            g to glowTick
        }
        if (cachedLensShader != null && cachedLensSource === source && cachedLensTick == tick) {
            return cachedLensShader!! to IntSize(source.width, source.height)
        }
        releaseLensShader()
        return runCatching {
            val img = Image.makeFromBitmap(source.asSkiaBitmap())
            val shader = img.makeShader(FilterTileMode.CLAMP, FilterTileMode.CLAMP, SamplingMode.LINEAR, null)
            cachedLensSource = source
            cachedLensTick = tick
            cachedLensImage = img
            cachedLensShader = shader
            shader to IntSize(source.width, source.height)
        }.getOrNull()
    }

    private fun releaseLensShader() {
        runCatching { cachedLensShader?.close() }
        runCatching { cachedLensImage?.close() }
        cachedLensShader = null
        cachedLensImage = null
        cachedLensSource = null
        cachedLensTick = -1
    }
}

/** What the panes frost: the colour field or wallpaper behind everything. Null when not glass. */
val LocalGlass = staticCompositionLocalOf<GlassBackdrop?> { null }

/** Light catching the edge: brightest at the top left, fading, a little back at the bottom right. */
fun glassEdge(strength: Float = 1f): Brush {
    // On a light theme a white edge vanishes, so the edge darkens instead.
    val light = Palette.Content.luminance() > 0.5f
    val ink = if (light) Color.Black else Color.White
    val scale = if (light) 0.45f * strength else strength
    return Brush.linearGradient(
        0f to ink.copy(alpha = 0.34f * scale),
        0.45f to ink.copy(alpha = 0.07f * scale),
        1f to ink.copy(alpha = 0.16f * scale),
        start = Offset.Zero,
        end = Offset.Infinite
    )
}

/**
 * Scoped Hybrid Liquid Glass lens modifier for floating hero controls
 * (Transport Bar capsule, active segmented pill).
 *
 * Uses [LiquidGlassLensShader] (SkSL optical bevel refraction + subtle rim
 * chromatic dispersion + Fresnel specular) sampling the already-cached low-res
 * backdrop from [GlassBackdrop]. Automatically falls back to [glassPane] when
 * [Glass.refractiveLens] is off, when no backdrop is available, or if the host
 * cannot compile SkSL runtime shaders.
 */
fun Modifier.liquidGlassLens(
    state: GlassBackdrop?,
    shape: Shape,
    cornerRadius: Dp,
    tint: Color,
    tintAlpha: Float = 0.42f,
    strength: Float = 1f,
    shadow: Dp = 0.dp
): Modifier = this
    .then(if (shadow > 0.dp) Modifier.shadow(shadow, shape, clip = false, ambientColor = Color.Black.copy(alpha = 0.45f), spotColor = Color.Black.copy(alpha = 0.45f)) else Modifier)
    .clip(shape)
    .then(LiquidGlassLensElement(state, cornerRadius, tint, tintAlpha, strength))
    .border(1.dp, glassEdge(1.1f), shape)

private data class LiquidGlassLensElement(
    val state: GlassBackdrop?,
    val cornerRadius: Dp,
    val tint: Color,
    val tintAlpha: Float,
    val strength: Float
) : ModifierNodeElement<LiquidGlassLensNode>() {
    override fun create(): LiquidGlassLensNode =
        LiquidGlassLensNode(state, cornerRadius, tint, tintAlpha, strength)

    override fun update(node: LiquidGlassLensNode) {
        val changed = node.state !== state ||
            node.cornerRadius != cornerRadius ||
            node.tint != tint ||
            node.tintAlpha != tintAlpha ||
            node.strength != strength
        node.state = state
        node.cornerRadius = cornerRadius
        node.tint = tint
        node.tintAlpha = tintAlpha
        node.strength = strength
        if (changed) node.invalidateDraw()
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "liquidGlassLens"
    }
}

private class LiquidGlassLensNode(
    var state: GlassBackdrop?,
    var cornerRadius: Dp,
    var tint: Color,
    var tintAlpha: Float,
    var strength: Float
) : Modifier.Node(), DrawModifierNode, GlobalPositionAwareModifierNode {

    private var positionInRoot: Offset = Offset.Zero

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        val pos = coordinates.positionInRoot()
        if (pos != positionInRoot) {
            positionInRoot = pos
            invalidateDraw()
        }
    }

    override fun ContentDrawScope.draw() {
        val backdrop = state
        val shaderImpl = if (Glass.refractiveLens) LiquidGlassLensShader.instance else null
        val rootSize = backdrop?.rootSize ?: IntSize.Zero
        // Reading glowTick subscribes this draw node to 12.5 fps glow updates without recomposition.
        @Suppress("UNUSED_VARIABLE")
        val tick = backdrop?.glowTick
        val paneTint = tint.copy(alpha = Glass.tint(tintAlpha))
        val lensSource = if (backdrop != null && shaderImpl != null && rootSize.width > 0 && rootSize.height > 0) {
            backdrop.lensBackdropShader(Palette.Base, Glass.blur().toPx(), rootSize.width, rootSize.height)
        } else {
            null
        }

        if (backdrop != null && shaderImpl != null && lensSource != null) {
            val (bgShader, texSize) = lensSource
            val dx = positionInRoot.x - backdrop.rootPosition.x
            val dy = positionInRoot.y - backdrop.rootPosition.y
            val light = Palette.Content.luminance() > 0.5f
            val brush = shaderImpl.brush(
                backdropShader = bgShader,
                width = size.width,
                height = size.height,
                originX = dx,
                originY = dy,
                rootWidth = rootSize.width.toFloat(),
                rootHeight = rootSize.height.toFloat(),
                texWidth = texSize.width.toFloat(),
                texHeight = texSize.height.toFloat(),
                cornerRadiusPx = cornerRadius.toPx(),
                tint = paneTint,
                lightTheme = light,
                strength = strength
            )
            drawRect(brush)
            drawRect(frostNoise, alpha = 0.025f)
        } else if (backdrop != null) {
            // Seamless fallback to the standard zero-blur glassPane appearance.
            val hasWallpaper = backdrop.wallpaper != null && rootSize.width > 0 && rootSize.height > 0
            if (hasWallpaper) {
                val blurred = backdrop.blurredWallpaper(Palette.Base, Glass.blur().toPx(), rootSize.width, rootSize.height, paneTint)
                if (blurred != null) {
                    val dx = positionInRoot.x - backdrop.rootPosition.x
                    val dy = positionInRoot.y - backdrop.rootPosition.y
                    withTransform({ translate(left = -dx, top = -dy) }) {
                        drawImage(blurred, dstSize = rootSize, filterQuality = FilterQuality.Low)
                    }
                } else {
                    drawRect(paneTint)
                }
            } else {
                drawRect(paneTint)
            }
            drawRect(frostNoise, alpha = 0.03f)
            val sheenHeight = size.height * 0.28f
            if (sheenHeight > 0f) {
                drawRect(
                    Brush.verticalGradient(
                        0f to Color.White.copy(alpha = 0.07f),
                        1f to Color.Transparent,
                        endY = sheenHeight
                    ),
                    size = Size(size.width, sheenHeight)
                )
            }
        } else {
            drawRect(tint.copy(alpha = 0.92f))
        }
        drawContent()
    }
}

/**
 * Compiled SkSL optical glass lens shader.
 *
 * Bends the sampled backdrop inward along the curved bevel of a rounded
 * capsule/rectangle with subtle chromatic dispersion strictly inside the rim
 * (leaving the interior flat and razor-sharp for text/icons), plus directional
 * Fresnel specular highlights and top sheen.
 */
internal class LiquidGlassLensShader private constructor(effect: RuntimeEffect) {

    private val builder = RuntimeShaderBuilder(effect)

    fun brush(
        backdropShader: org.jetbrains.skia.Shader,
        width: Float,
        height: Float,
        originX: Float,
        originY: Float,
        rootWidth: Float,
        rootHeight: Float,
        texWidth: Float,
        texHeight: Float,
        cornerRadiusPx: Float,
        tint: Color,
        lightTheme: Boolean,
        strength: Float = 1f
    ): ShaderBrush {
        builder.child("backdrop", backdropShader)
        builder.uniform("resolution", width.coerceAtLeast(1f), height.coerceAtLeast(1f))
        builder.uniform("origin", originX, originY)
        builder.uniform("rootSize", rootWidth.coerceAtLeast(1f), rootHeight.coerceAtLeast(1f))
        builder.uniform("texSize", texWidth.coerceAtLeast(1f), texHeight.coerceAtLeast(1f))
        builder.uniform("cornerRadius", cornerRadiusPx.coerceAtLeast(1f))
        builder.uniform("tintColor", tint.red, tint.green, tint.blue, tint.alpha)
        builder.uniform("lightTheme", if (lightTheme) 1f else 0f)
        builder.uniform("strength", strength.coerceIn(0f, 1.5f))
        return ShaderBrush(builder.makeShader())
    }

    companion object {
        val instance: LiquidGlassLensShader? by lazy {
            runCatching { LiquidGlassLensShader(RuntimeEffect.makeForShader(LIQUID_GLASS_SKSL)) }.getOrNull()
        }
    }
}

private const val LIQUID_GLASS_SKSL = """
uniform shader backdrop;
uniform float2 resolution;
uniform float2 origin;
uniform float2 rootSize;
uniform float2 texSize;
uniform float cornerRadius;
uniform float4 tintColor;
uniform float lightTheme;
uniform float strength;

float roundedBoxSdf(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + float2(r);
    return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - r;
}

half4 main(float2 fragCoord) {
    float2 halfSize = resolution * 0.5;
    float r = clamp(cornerRadius, 1.0, min(halfSize.x, halfSize.y));
    float2 p = fragCoord - halfSize;

    float d = roundedBoxSdf(p, halfSize, r);

    float eps = 1.0;
    float2 grad = float2(
        roundedBoxSdf(p + float2(eps, 0.0), halfSize, r) - roundedBoxSdf(p - float2(eps, 0.0), halfSize, r),
        roundedBoxSdf(p + float2(0.0, eps), halfSize, r) - roundedBoxSdf(p - float2(0.0, eps), halfSize, r)
    );
    float2 n = grad / max(length(grad), 0.0001);

    // Keep the centre flat for crisp text/icons; bend optics smoothly inside the outer bevel.
    float bevel = clamp(min(resolution.x, resolution.y) * 0.34, 8.0, 22.0);
    float rim = smoothstep(-bevel, 0.0, d);
    float lensCurve = rim * rim;

    float2 safeRoot = max(rootSize, float2(1.0));
    float2 rootPos = origin + fragCoord;
    float2 refractShift = -n * (14.0 * strength * lensCurve);

    // Subtle chromatic dispersion strictly along the curved rim.
    float disp = 2.2 * strength * lensCurve * rim;
    float2 uvMin = float2(0.5);
    float2 uvMax = max(texSize - float2(0.5), float2(0.5));
    float2 uvR = clamp(((rootPos + refractShift + n * disp) / safeRoot) * texSize, uvMin, uvMax);
    float2 uvG = clamp(((rootPos + refractShift) / safeRoot) * texSize, uvMin, uvMax);
    float2 uvB = clamp(((rootPos + refractShift - n * disp) / safeRoot) * texSize, uvMin, uvMax);

    half rCol = backdrop.eval(uvR).r;
    half gCol = backdrop.eval(uvG).g;
    half bCol = backdrop.eval(uvB).b;
    half3 refracted = half3(rCol, gCol, bCol);

    half3 tinted = mix(refracted, half3(tintColor.rgb), half(tintColor.a));

    float2 lightDir = normalize(float2(-0.65, -0.76));
    float topLeftSpec = pow(max(dot(n, lightDir), 0.0), 2.2);
    float bottomRightSpec = pow(max(dot(n, -lightDir), 0.0), 3.0) * 0.45;
    float edgeLine = smoothstep(-2.4, -0.2, d);
    float specFactor = (topLeftSpec + bottomRightSpec) * (0.22 * lensCurve + 0.48 * edgeLine);

    float sheen = smoothstep(0.32, 0.0, fragCoord.y / max(resolution.y, 1.0)) * 0.065;
    float specScale = lightTheme > 0.5 ? 0.55 : 0.90;
    half3 finalRgb = clamp(tinted + half3(1.0) * half((specFactor * specScale + sheen) * strength), half3(0.0), half3(1.0));
    return half4(finalRgb, 1.0);
}
"""

/**
 * A pane of glass: what is behind it frosted and tinted with [tint], an edge
 * that catches the light, a sheen along the top and a soft shadow. Without a
 * [state] behind it, it is the tint alone, nearly solid.
 */
fun Modifier.glassPane(
    state: GlassBackdrop?,
    shape: Shape,
    tint: Color,
    tintAlpha: Float = 0.5f,
    shadow: Dp = 0.dp
): Modifier = this
    .then(if (shadow > 0.dp) Modifier.shadow(shadow, shape, clip = false, ambientColor = Color.Black.copy(alpha = 0.45f), spotColor = Color.Black.copy(alpha = 0.45f)) else Modifier)
    .clip(shape)
    .then(GlassPaneElement(state, tint, tintAlpha))
    .border(1.dp, glassEdge(), shape)

private data class GlassPaneElement(
    val state: GlassBackdrop?,
    val tint: Color,
    val tintAlpha: Float
) : ModifierNodeElement<GlassPaneNode>() {
    override fun create(): GlassPaneNode = GlassPaneNode(state, tint, tintAlpha)

    override fun update(node: GlassPaneNode) {
        val changed = node.state !== state || node.tint != tint || node.tintAlpha != tintAlpha
        node.state = state
        node.tint = tint
        node.tintAlpha = tintAlpha
        if (changed) node.invalidateDraw()
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "glassPane"
    }
}

private class GlassPaneNode(
    var state: GlassBackdrop?,
    var tint: Color,
    var tintAlpha: Float
) : Modifier.Node(), DrawModifierNode, GlobalPositionAwareModifierNode {

    private var positionInRoot: Offset = Offset.Zero

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        val pos = coordinates.positionInRoot()
        if (pos != positionInRoot) {
            positionInRoot = pos
            if (state?.wallpaper != null) invalidateDraw()
        }
    }

    override fun ContentDrawScope.draw() {
        val backdrop = state
        if (backdrop != null) {
            val paneTint = tint.copy(alpha = Glass.tint(tintAlpha))
            val rootSize = backdrop.rootSize
            val hasWallpaper = backdrop.wallpaper != null && rootSize.width > 0 && rootSize.height > 0
            if (hasWallpaper) {
                val blurPx = Glass.blur().toPx()
                val blurred = backdrop.blurredWallpaper(Palette.Base, blurPx, rootSize.width, rootSize.height, paneTint)
                if (blurred != null) {
                    val dx = positionInRoot.x - backdrop.rootPosition.x
                    val dy = positionInRoot.y - backdrop.rootPosition.y
                    withTransform({ translate(left = -dx, top = -dy) }) {
                        drawImage(
                            image = blurred,
                            dstSize = rootSize,
                            filterQuality = FilterQuality.Low
                        )
                    }
                } else {
                    drawRect(paneTint)
                }
            } else {
                // Over the drifting ColourField, the four radial lights are already soft:
                // composite the pane tint directly without an extra offscreen blur pass.
                drawRect(paneTint)
            }
            drawRect(frostNoise, alpha = 0.03f)
        } else {
            drawRect(tint.copy(alpha = 0.92f))
        }
        // The sheen: a little light along the top of the pane (only the top 28% has alpha > 0).
        val sheenHeight = size.height * 0.28f
        if (sheenHeight > 0f) {
            drawRect(
                Brush.verticalGradient(
                    0f to Color.White.copy(alpha = 0.07f),
                    1f to Color.Transparent,
                    endY = sheenHeight
                ),
                size = Size(size.width, sheenHeight)
            )
        }
        drawContent()
    }
}

/** Subtle frosted-glass grain, built once as a tileable 128x128 bitmap. */
private val frostNoise: ShaderBrush by lazy {
    val side = 128
    val random = Random(42)
    val bytes = ByteArray(side * side * 4)
    var i = 0
    while (i < bytes.size) {
        val v = random.nextInt(256).toByte()
        bytes[i] = v
        bytes[i + 1] = v
        bytes[i + 2] = v
        bytes[i + 3] = 0xFF.toByte()
        i += 4
    }
    val bmp = Bitmap()
    bmp.allocN32Pixels(side, side, true)
    bmp.installPixels(bytes)
    bmp.setImmutable()
    val image = Image.makeFromBitmap(bmp).use { it.toComposeImageBitmap() }
    ShaderBrush(ImageShader(image, TileMode.Repeated, TileMode.Repeated))
}

/**
 * Two-stage cache for the blurred wallpaper behind liquid-glass panes.
 *
 * Stage 1 crops and dims the wallpaper once at reduced resolution ([BLUR_LONG_SIDE]),
 * matching [Wallpaper]'s `ContentScale.Crop`. Stage 2 applies Skia's clamped
 * Gaussian blur at the scaled sigma. Steady frames hit Stage 2 directly (zero
 * blur work); dragging the see-through slider hits Stage 1 and only re-blurs
 * the small surface (~1-2 ms even on CPU).
 */
internal class BlurredWallpaperCache {
    private var cropped: ImageBitmap? = null
    private var cropWallpaper: ImageBitmap? = null
    private var cropDim: Float = Float.NaN
    private var cropBase: Color = Color.Unspecified
    private var cropW: Int = 0
    private var cropH: Int = 0

    private var blurred: ImageBitmap? = null
    private var blurSource: ImageBitmap? = null
    private var blurSigmaBucket: Int = -1

    // Stage 3: per-pane tinted copies of Stage 2 (at most 3-4 distinct pane tints exist),
    // turning each pane's background into a single opaque drawImage blit instead of a
    // full-pane blit plus a full-pane translucent alpha blend.
    private var tintedSource: ImageBitmap? = null
    private val tinted = LinkedHashMap<Int, ImageBitmap>(8, 0.75f, true)

    /** How many times a new blur was rasterised; for tests to verify steady frames do none. */
    internal var blurBuilds: Int = 0
        private set

    /** Releases all cached wallpaper bitmaps so removing a wallpaper frees its RAM immediately. */
    fun clear() {
        cropped = null
        cropWallpaper = null
        cropDim = Float.NaN
        cropBase = Color.Unspecified
        cropW = 0
        cropH = 0
        blurred = null
        blurSource = null
        blurSigmaBucket = -1
        tintedSource = null
        tinted.clear()
    }

    fun getTinted(
        wallpaper: ImageBitmap,
        dim: Float,
        base: Color,
        blurRadiusPx: Float,
        rootWidth: Int,
        rootHeight: Int,
        tint: Color
    ): ImageBitmap {
        val baseBlurred = get(wallpaper, dim, base, blurRadiusPx, rootWidth, rootHeight)
        if (tintedSource !== baseBlurred) {
            tinted.clear()
            tintedSource = baseBlurred
        }
        val argb = tint.toArgb()
        tinted[argb]?.let { return it }
        val built = buildTinted(baseBlurred, argb)
        if (tinted.size >= MAX_TINTED_ENTRIES) {
            val eldest = tinted.keys.firstOrNull()
            if (eldest != null) tinted.remove(eldest)
        }
        tinted[argb] = built
        return built
    }

    private fun buildTinted(source: ImageBitmap, tintArgb: Int): ImageBitmap {
        val sw = source.width
        val sh = source.height
        val surface = Surface.makeRasterN32Premul(sw, sh)
        try {
            val canvas = surface.canvas
            Image.makeFromBitmap(source.asSkiaBitmap()).use { src ->
                canvas.drawImage(src, 0f, 0f)
            }
            Paint().use { p ->
                p.color = tintArgb
                canvas.drawRect(Rect.makeWH(sw.toFloat(), sh.toFloat()), p)
            }
            return surface.makeImageSnapshot().use { it.toComposeImageBitmap() }
        } finally {
            surface.close()
        }
    }

    fun get(
        wallpaper: ImageBitmap,
        dim: Float,
        base: Color,
        blurRadiusPx: Float,
        rootWidth: Int,
        rootHeight: Int
    ): ImageBitmap {
        val w = rootWidth.coerceAtLeast(1)
        val h = rootHeight.coerceAtLeast(1)
        val shrink = max(1f, max(w, h) / BLUR_LONG_SIDE)
        val sw = (w / shrink).roundToInt().coerceAtLeast(1)
        val sh = (h / shrink).roundToInt().coerceAtLeast(1)

        val stage1 = if (
            cropped != null &&
            cropWallpaper === wallpaper &&
            cropDim == dim &&
            cropBase == base &&
            cropW == sw &&
            cropH == sh
        ) {
            cropped!!
        } else {
            buildCropped(wallpaper, dim, base, sw, sh).also {
                cropped = it
                cropWallpaper = wallpaper
                cropDim = dim
                cropBase = base
                cropW = sw
                cropH = sh
                blurred = null
                blurSource = null
            }
        }

        // Standard Skia radius-to-sigma conversion, scaled down to the reduced surface.
        val sigma = if (blurRadiusPx > 0f) (0.57735f * blurRadiusPx + 0.5f) / shrink else 0f
        if (sigma <= 0.1f) return stage1

        // Quantise to 0.25 px steps so tiny density jitter does not miss the cache.
        val bucket = (sigma * 4f).roundToInt()
        if (blurred != null && blurSource === stage1 && blurSigmaBucket == bucket) {
            return blurred!!
        }
        blurBuilds++
        return buildBlurred(stage1, bucket / 4f).also {
            blurred = it
            blurSource = stage1
            blurSigmaBucket = bucket
        }
    }

    private fun buildCropped(wallpaper: ImageBitmap, dim: Float, base: Color, sw: Int, sh: Int): ImageBitmap {
        val imgW = wallpaper.width.toFloat().coerceAtLeast(1f)
        val imgH = wallpaper.height.toFloat().coerceAtLeast(1f)
        val dstW = sw.toFloat()
        val dstH = sh.toFloat()
        val scale = max(dstW / imgW, dstH / imgH)
        val srcW = dstW / scale
        val srcH = dstH / scale
        val srcLeft = (imgW - srcW) * 0.5f
        val srcTop = (imgH - srcH) * 0.5f
        val surface = Surface.makeRasterN32Premul(sw, sh)
        try {
            val canvas = surface.canvas
            canvas.clear(base.toArgb())
            Image.makeFromBitmap(wallpaper.asSkiaBitmap()).use { src ->
                canvas.drawImageRect(
                    src,
                    Rect.makeXYWH(srcLeft, srcTop, srcW, srcH),
                    Rect.makeWH(dstW, dstH),
                    SMOOTH_SAMPLING,
                    null,
                    true
                )
            }
            if (dim > 0f) {
                Paint().use { p ->
                    p.color = base.copy(alpha = dim.coerceIn(0f, 1f)).toArgb()
                    canvas.drawRect(Rect.makeWH(dstW, dstH), p)
                }
            }
            return surface.makeImageSnapshot().use { it.toComposeImageBitmap() }
        } finally {
            surface.close()
        }
    }

    private fun buildBlurred(stage1: ImageBitmap, sigma: Float): ImageBitmap {
        val sw = stage1.width
        val sh = stage1.height
        val surface = Surface.makeRasterN32Premul(sw, sh)
        try {
            val canvas = surface.canvas
            Image.makeFromBitmap(stage1.asSkiaBitmap()).use { src ->
                ImageFilter.makeBlur(sigma, sigma, FilterTileMode.CLAMP).use { filter ->
                    Paint().use { p ->
                        p.imageFilter = filter
                        canvas.drawImage(src, 0f, 0f, p)
                    }
                }
            }
            return surface.makeImageSnapshot().use { it.toComposeImageBitmap() }
        } finally {
            surface.close()
        }
    }

    companion object {
        /** Longest side of the cached blurred wallpaper, in pixels. */
        internal const val BLUR_LONG_SIDE = 480f
        private const val MAX_TINTED_ENTRIES = 8
        private val SMOOTH_SAMPLING = FilterMipmap(FilterMode.LINEAR, MipmapMode.LINEAR)
    }
}

/**
 * Thinner glass, for what sits on a pane: a panel, a button, a field. It
 * shows the pane through it, with the same lit edge.
 */
fun Modifier.glassChip(shape: Shape, fill: Float = 0.06f, edge: Float = 0.8f): Modifier {
    // White frost reads on both: faint over a dark pane, stronger over a light one.
    val light = Palette.Content.luminance() > 0.5f
    return this
        .clip(shape)
        .background(Color.White.copy(alpha = if (light) (fill * 4f).coerceAtMost(0.5f) else fill))
        .border(1.dp, glassEdge(edge), shape)
}

/**
 * A card or a row on a page: thinner glass when glass is on, rounder; else
 * the solid raised surface with its line. [edge] other than the line colour
 * (a row being previewed, say) is kept in both.
 */
fun Modifier.card(corner: Dp, hovered: Boolean = false, edge: Color = Palette.Line): Modifier =
    if (Glass.on) {
        val shape = RoundedCornerShape(corner + 6.dp)
        val lit = this.glassChip(shape, fill = if (hovered) 0.11f else 0.05f)
        if (edge != Palette.Line) lit.border(1.dp, edge, shape) else lit
    } else {
        val shape = RoundedCornerShape(corner)
        this.clip(shape).background(if (hovered) Palette.Hover else Palette.Raised).border(1.dp, edge, shape)
    }

/**
 * Something floating over the page - a note, a dialog: nearly solid, so what
 * is under it doesn't show through the words, with glass's lit edge and a
 * deeper shadow when glass is on.
 */
fun Modifier.floating(corner: Dp): Modifier =
    if (Glass.on) {
        val shape = RoundedCornerShape(corner + 8.dp)
        this.shadow(24.dp, shape).clip(shape).background(Palette.Raised.copy(alpha = 0.9f)).border(1.dp, glassEdge(1.2f), shape)
    } else {
        val shape = RoundedCornerShape(corner)
        this.clip(shape).background(Palette.Raised).border(1.dp, Palette.Line, shape)
    }

/** What the glass floats over: the wallpaper when there is one, else a slowly drifting field of the theme's colours. */
@Composable
fun GlassBackground(
    wallpaper: ImageBitmap?,
    dim: Float,
    modifier: Modifier = Modifier,
    backdrop: GlassBackdrop? = null
) {
    if (backdrop != null) {
        SideEffect { backdrop.update(wallpaper, dim) }
    }
    val hostModifier = if (backdrop != null) {
        modifier.onGloballyPositioned { coords ->
            backdrop.updateBounds(coords.positionInRoot(), coords.size)
        }
    } else {
        modifier
    }
    Box(hostModifier.background(Palette.Base)) {
        if (wallpaper != null) {
            // Dimmed less than behind solid panes: the glass does its own dimming.
            Wallpaper(wallpaper, dim * 0.6f, Modifier.matchParentSize())
        } else {
            ColourField(Modifier.matchParentSize(), backdrop = backdrop)
        }
    }
}

/**
 * Four soft lights in the theme's colours, drifting a full slow circle about
 * once a minute. Drawn in its own graphics layer with the phase read only in
 * the draw pass, so each tick repaints the glow without recomposing or
 * re-recording the panes in front, and pauses while the window isn't focused.
 */
@Composable
private fun ColourField(modifier: Modifier, backdrop: GlassBackdrop? = null) {
    val motion = LocalBackdropMotion.current
    val focused = LocalWindowInfo.current.isWindowFocused || motion.animateWhenUnfocused
    val phase = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(focused) {
        while (focused) {
            delay(80)
            phase.floatValue = (phase.floatValue + 0.00133f) % 1f
        }
    }
    val light = Palette.Base.luminance() > 0.5f
    val colourful = Glass.colourful
    val lights = remember(Palette.Accent, Palette.Base, light, colourful) {
        glassLights(Palette.Accent, Palette.Base, light, colourful)
    }
    val base = Palette.Base
    val cache = remember { GlowCache() }
    Spacer(
        modifier
            .graphicsLayer()
            .drawBehind {
                val updated = cache.draw(this, base, lights, phase.floatValue, light)
                if (updated != null) backdrop?.updateGlow(updated)
            }
    )
}

/**
 * The glow drawn small and stretched to the window. It is soft all over (four
 * huge radial gradients), so 320 px on the longest side shows it just as well
 * with 4x fewer pixels to rasterise and upload than 640 px, and it only
 * changes twelve times a second while the window repaints sixty.
 */
internal class GlowCache {
    private val drawScope = CanvasDrawScope()
    private val unitDensity = Density(1f)
    private var small: ImageBitmap? = null
    private var lastW: Int = 0
    private var lastH: Int = 0
    private var lastBase: Color = Color.Unspecified
    private var lastLights: List<Color>? = null
    private var lastPhase: Float = Float.NaN
    private var lastLight: Boolean = false

    /** Draws the glow and returns the newly rasterised low-res bitmap whenever it changed. */
    fun draw(scope: DrawScope, base: Color, lights: List<Color>, phase: Float, light: Boolean): ImageBitmap? = with(scope) {
        val w = size.width.toInt().coerceAtLeast(1)
        val h = size.height.toInt().coerceAtLeast(1)
        val shrink = max(1f, max(w, h) / GLOW_LONG_SIDE)
        val sw = (w / shrink).toInt().coerceAtLeast(1)
        val sh = (h / shrink).toInt().coerceAtLeast(1)
        var changed: ImageBitmap? = null
        if (
            small == null ||
            lastW != sw ||
            lastH != sh ||
            lastBase != base ||
            lastLights != lights ||
            lastPhase != phase ||
            lastLight != light
        ) {
            val image = small?.takeIf { it.width == sw && it.height == sh } ?: ImageBitmap(sw, sh)
            drawScope.draw(unitDensity, LayoutDirection.Ltr, GraphicsCanvas(image), Size(sw.toFloat(), sh.toFloat())) {
                drawGlassGlow(base, lights, phase, light)
            }
            small = image
            changed = image
            lastW = sw
            lastH = sh
            lastBase = base
            lastLights = lights
            lastPhase = phase
            lastLight = light
        }
        drawImage(small!!, dstSize = IntSize(w, h), filterQuality = FilterQuality.Low)
        changed
    }
}

/** The longest side of the small glow, in pixels. */
private const val GLOW_LONG_SIDE = 320f

/**
 * The glow itself: [lights] (as [glassLights] returns them) drifting about
 * [base] at [phase], 0 to 1 round the circle. Apart from the composable so it
 * can be drawn, and looked at, on its own.
 */
internal fun DrawScope.drawGlassGlow(base: Color, lights: List<Color>, phase: Float, light: Boolean) {
    drawRect(base)
    val w = size.width
    val h = size.height
    val reach = max(w, h)
    val t = phase * 2 * PI
    // Brighter lights on a dark theme, where the panes darken what comes through.
    val lift = if (light) 1f else 1.35f
    fun light(colour: Color, x: Double, y: Double, radius: Float, strength: Float) {
        val centre = Offset((w * x).toFloat(), (h * y).toFloat())
        drawCircle(
            Brush.radialGradient(
                0f to colour.copy(alpha = strength),
                0.45f to colour.copy(alpha = strength * 0.45f),
                1f to Color.Transparent,
                center = centre,
                radius = radius
            ),
            radius = radius,
            center = centre
        )
    }
    light(lights[0], 0.18 + 0.12 * sin(t), 0.22 + 0.10 * cos(t * 2), reach * 0.55f, (0.55f * lift).coerceAtMost(0.85f))
    light(lights[1], 0.86 + 0.08 * cos(t), 0.30 + 0.14 * sin(t * 2 + 1), reach * 0.50f, (0.45f * lift).coerceAtMost(0.85f))
    light(lights[2], 0.55 + 0.16 * sin(t + 2), 0.92 + 0.07 * cos(t * 3), reach * 0.60f, (0.50f * lift).coerceAtMost(0.85f))
    light(lights[3], 0.04 + 0.06 * cos(t * 2 + 2), 0.96 + 0.05 * sin(t), reach * 0.40f, (0.35f * lift).coerceAtMost(0.85f))
}

/**
 * The four colours of the glow: the accent's light, a neighbour of it, the
 * theme's own surface lit from within, and a second neighbour.
 *
 * Calm (the default): every light is the accent's hue, give or take 22 degrees,
 * at about the accent's own strength of colour, capped, so the glow reads as one
 * colour mood, the theme's. The themes are built as one accent over quiet
 * surfaces; four unrelated hues behind them undid that. Dark themes get a
 * brighter, light themes a paler glow, as the panes darken or lighten what
 * comes through. [colourful] spreads the hues right round instead, with the
 * colour held below neon.
 *
 * Worked in OKLCH, where a hue turn doesn't change how light a colour looks, so
 * the lights stay as bright as each other whatever the accent.
 */
internal fun glassLights(accent: Color, base: Color, light: Boolean, colourful: Boolean): List<Color> {
    val (_, accentChroma, hue) = toOklch(accent)
    val baseLightness = toOklch(base).first
    // The accent's own colour, held down; a grey accent keeps a grey glow.
    val cap = when {
        colourful -> if (light) 0.128 else 0.165
        else -> if (light) 0.098 else 0.138
    }
    val chroma = (accentChroma * 0.95).coerceIn(min(accentChroma, 0.04), cap)
    // On a light theme the glow sits just under the page's own lightness, so the dark words keep their contrast.
    val bright = if (light) (baseLightness - 0.08).coerceIn(0.8, 0.9) else 0.50
    val soft = if (light) (bright + 0.03).coerceAtMost(0.93) else 0.44
    if (colourful) {
        return listOf(
            fromOklch(bright, chroma, hue),
            fromOklch(bright, chroma, hue + 55),
            fromOklch(soft, chroma, hue + 130),
            fromOklch(soft, chroma, hue - 60)
        )
    }
    // The surface light: the theme's own base, raised a little and tinted with the accent.
    val surface = if (light) (baseLightness - 0.05).coerceIn(0.8, 0.95) else (baseLightness + 0.24).coerceIn(0.32, 0.5)
    return listOf(
        fromOklch(bright, chroma, hue),
        fromOklch(bright - 0.04, chroma * 0.8, hue + 22),
        fromOklch(surface, chroma * 0.55, hue),
        fromOklch(soft, chroma * 0.8, hue - 22)
    )
}

private fun linear(v: Float): Double = if (v <= 0.04045f) v / 12.92 else Math.pow((v + 0.055) / 1.055, 2.4)

private fun gamma(v: Double): Float {
    val c = v.coerceIn(0.0, 1.0)
    return (if (c <= 0.0031308) c * 12.92 else 1.055 * Math.pow(c, 1 / 2.4) - 0.055).toFloat()
}

/** Lightness, chroma and hue in degrees (Ottosson's OKLCH). */
internal fun toOklch(c: Color): Triple<Double, Double, Double> {
    val r = linear(c.red)
    val g = linear(c.green)
    val b = linear(c.blue)
    val l = Math.cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b)
    val m = Math.cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b)
    val s = Math.cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b)
    val lightness = 0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s
    val a = 1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s
    val bb = 0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s
    return Triple(lightness, Math.hypot(a, bb), (Math.toDegrees(Math.atan2(bb, a)) + 360.0) % 360.0)
}

/** The sRGB colour at that OKLCH; one outside the screen's range loses colour, not lightness or hue, until it fits. */
internal fun fromOklch(lightness: Double, chroma: Double, hue: Double): Color {
    fun at(c: Double): DoubleArray {
        val a = c * Math.cos(Math.toRadians(hue))
        val b = c * Math.sin(Math.toRadians(hue))
        val l = Math.pow(lightness + 0.3963377774 * a + 0.2158037573 * b, 3.0)
        val m = Math.pow(lightness - 0.1055613458 * a - 0.0638541728 * b, 3.0)
        val s = Math.pow(lightness - 0.0894841775 * a - 1.2914855480 * b, 3.0)
        return doubleArrayOf(
            4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s,
            -1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s,
            -0.0041960863 * l - 0.7034186147 * m + 1.7076147010 * s
        )
    }
    var c = chroma
    var rgb = at(c)
    var tries = 0
    while (rgb.any { it < -0.0005 || it > 1.0005 } && tries++ < 40) {
        c *= 0.93
        rgb = at(c)
    }
    return Color(gamma(rgb[0]), gamma(rgb[1]), gamma(rgb[2]))
}
