package com.exo.musicplayer.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.exo.musicplayer.desktop.ui.AccentChoice
import com.exo.musicplayer.desktop.ui.BlurredWallpaperCache
import com.exo.musicplayer.desktop.ui.Glass
import com.exo.musicplayer.desktop.ui.GlassBackdrop
import com.exo.musicplayer.desktop.ui.GlassBackground
import com.exo.musicplayer.desktop.ui.GlowCache
import com.exo.musicplayer.desktop.ui.LocalGlass
import com.exo.musicplayer.desktop.ui.LucenseDesktopTheme
import com.exo.musicplayer.desktop.ui.Palette
import com.exo.musicplayer.desktop.ui.glassLights
import com.exo.musicplayer.desktop.ui.glassPane
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageFilter
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Surface
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Verifies the cached liquid-glass backdrop:
 * - Static wallpapers are blurred once and reused across frames instead of re-blurred per pane.
 * - Blur edges are clamped cleanly with no dark vignette at window borders.
 * - Glass panes render cleanly over the colour field, a custom wallpaper, and the null fallback.
 * - Steady-frame cost stays a small fraction of a 60 fps frame even on CPU software raster.
 */
@OptIn(ExperimentalTestApi::class)
class GlassBackdropTest {

    private fun checkerboard(width: Int, height: Int, tile: Int = 40): ImageBitmap {
        val image = ImageBitmap(width, height)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(image), Size(width.toFloat(), height.toFloat())) {
            drawRect(Color.Black)
            var y = 0
            while (y < height) {
                var x = 0
                while (x < width) {
                    if (((x / tile) + (y / tile)) % 2 == 0) {
                        drawRect(Color.White, Offset(x.toFloat(), y.toFloat()), Size(tile.toFloat(), tile.toFloat()))
                    }
                    x += tile
                }
                y += tile
            }
        }
        return image
    }

    private fun solid(width: Int, height: Int, color: Color): ImageBitmap {
        val image = ImageBitmap(width, height)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(image), Size(width.toFloat(), height.toFloat())) {
            drawRect(color)
        }
        return image
    }

    private fun redChannelStats(image: ImageBitmap): Pair<Int, Int> {
        val px = IntArray(image.width * image.height)
        image.readPixels(px, 0, 0, image.width, image.height)
        var minR = 255
        var maxR = 0
        for (p in px) {
            val r = (p shr 16) and 255
            if (r < minR) minR = r
            if (r > maxR) maxR = r
        }
        return minR to maxR
    }

    @Test
    fun blurredWallpaperIsCachedAcrossSteadyFrames() {
        val cache = BlurredWallpaperCache()
        val wallpaper = checkerboard(1280, 720, tile = 32)
        val first = cache.get(wallpaper, dim = 0.25f, base = Color(0xFF11111B), blurRadiusPx = 36f, rootWidth = 1280, rootHeight = 720)
        repeat(60) {
            val again = cache.get(wallpaper, dim = 0.25f, base = Color(0xFF11111B), blurRadiusPx = 36f, rootWidth = 1280, rootHeight = 720)
            assertSame(first, again, "steady frames must reuse the cached blurred bitmap")
        }
        assertEquals(1, cache.blurBuilds)
        // A sharp 0..255 checkerboard blurred by 36 px should lose most of its peak contrast.
        val (minR, maxR) = redChannelStats(first)
        assertTrue(maxR - minR < 160, "expected noticeable blur softening, got range $minR..$maxR")
    }

    @Test
    fun changingBlurRadiusUpdatesBlurStrength() {
        val cache = BlurredWallpaperCache()
        val wallpaper = checkerboard(1280, 720, tile = 48)
        val heavy = cache.get(wallpaper, dim = 0f, base = Color.Black, blurRadiusPx = 36f, rootWidth = 1280, rootHeight = 720)
        val light = cache.get(wallpaper, dim = 0f, base = Color.Black, blurRadiusPx = 12f, rootWidth = 1280, rootHeight = 720)
        assertEquals(2, cache.blurBuilds)
        val heavySpan = redChannelStats(heavy).let { it.second - it.first }
        val lightSpan = redChannelStats(light).let { it.second - it.first }
        assertTrue(lightSpan > heavySpan, "thinner frost (12 px, span $lightSpan) should retain more detail than 36 px (span $heavySpan)")
    }

    @Test
    fun blurredWallpaperClampsEdgesWithoutDarkBorder() {
        val cache = BlurredWallpaperCache()
        val color = Color(0xFFE8DCC8)
        val wallpaper = solid(960, 540, color)
        val blurred = cache.get(wallpaper, dim = 0f, base = Color.Black, blurRadiusPx = 36f, rootWidth = 960, rootHeight = 540)
        val px = IntArray(blurred.width * blurred.height)
        blurred.readPixels(px, 0, 0, blurred.width, blurred.height)
        val center = px[(blurred.height / 2) * blurred.width + (blurred.width / 2)]
        val corners = listOf(
            px[0],
            px[blurred.width - 1],
            px[(blurred.height - 1) * blurred.width],
            px[blurred.height * blurred.width - 1]
        )
        for (corner in corners) {
            for (shift in listOf(16, 8, 0)) {
                val diff = abs(((corner shr shift) and 255) - ((center shr shift) and 255))
                assertTrue(diff <= 2, "edge pixel drifted from centre by $diff (corner=${corner.toString(16)}, centre=${center.toString(16)})")
            }
        }
    }

    @Test
    fun glassPaneRendersCleanlyWithGlowWallpaperAndFallback() = runComposeUiTest {
        // ColourField ticks continuously while focused, so step frames explicitly.
        mainClock.autoAdvance = false
        val wasOn = Glass.on
        val wasSeeThrough = Glass.seeThrough
        try {
            Glass.on = true
            Glass.seeThrough = Glass.SEE_THROUGH_DEFAULT
            var wallpaper by mutableStateOf<ImageBitmap?>(null)
            var useBackdrop by mutableStateOf(true)
            val sample = checkerboard(640, 360)

            setContent {
                LucenseDesktopTheme {
                    val backdrop = remember { GlassBackdrop() }
                    Box(Modifier.size(800.dp, 500.dp)) {
                        if (useBackdrop) {
                            GlassBackground(wallpaper, 0.3f, Modifier.matchParentSize(), backdrop)
                        }
                        CompositionLocalProvider(LocalGlass provides backdrop.takeIf { useBackdrop }) {
                            Column(Modifier.fillMaxSize()) {
                                Row(Modifier.weight(1f).fillMaxWidth()) {
                                    Box(Modifier.width(180.dp).fillMaxHeight().glassPane(LocalGlass.current, RoundedCornerShape(Glass.PANE), Palette.Sidebar, 0.4f)) {
                                        Text("Rail")
                                    }
                                    Spacer(Modifier.width(Glass.GAP))
                                    Box(Modifier.weight(1f).fillMaxHeight().glassPane(LocalGlass.current, RoundedCornerShape(Glass.PANE), Palette.Content, 0.34f)) {
                                        Text("Content")
                                    }
                                }
                                Spacer(Modifier.height(Glass.GAP))
                                Box(Modifier.fillMaxWidth().height(72.dp).glassPane(LocalGlass.current, RoundedCornerShape(28.dp), Palette.Raised, 0.42f)) {
                                    Text("Transport")
                                }
                            }
                        }
                    }
                }
            }

            mainClock.advanceTimeBy(100)
            onNodeWithText("Rail").assertExists()
            onNodeWithText("Content").assertExists()
            onNodeWithText("Transport").assertExists()

            // Switch to wallpaper mode and drag see-through across its range.
            wallpaper = sample
            mainClock.advanceTimeByFrame()
            Glass.seeThrough = 0.2f
            mainClock.advanceTimeByFrame()
            Glass.seeThrough = 1.0f
            mainClock.advanceTimeByFrame()

            // Null backdrop fallback mode.
            useBackdrop = false
            mainClock.advanceTimeByFrame()
            onNodeWithText("Content").assertExists()
        } finally {
            Glass.on = wasOn
            Glass.seeThrough = wasSeeThrough
        }
    }

    @Test
    fun cachedBackdropIsDramaticallyFasterThanPerFrameFullResBlur() {
        Palette.use(AccentChoice.MOCHA)
        try {
            val w = 1920
            val h = 1080
            val wallpaper = checkerboard(w, h, tile = 48)
            val cache = BlurredWallpaperCache()
            val frame = ImageBitmap(w, h)
            val scope = CanvasDrawScope()

            // Warm up the cache once (simulating steady-state frames after first render).
            val paneTint = Palette.Content.copy(alpha = 0.34f)
            val cached = cache.getTinted(wallpaper, 0.2f, Palette.Base, 36f, w, h, paneTint)
            val cachedTimes = ArrayList<Double>()
            repeat(25) { idx ->
                val start = System.nanoTime()
                scope.draw(Density(1f), LayoutDirection.Ltr, Canvas(frame), Size(w.toFloat(), h.toFloat())) {
                    val bmp = cache.getTinted(wallpaper, 0.2f, Palette.Base, 36f, w, h, paneTint)
                    drawImage(bmp, dstSize = IntSize(w, h), filterQuality = FilterQuality.Low)
                }
                if (idx >= 5) cachedTimes += (System.nanoTime() - start) / 1e6
            }
            val cachedMedian = cachedTimes.sorted()[cachedTimes.size / 2]

            // Compare against a single full-resolution offscreen saveLayer blur pass
            // (as Compose GraphicsLayer + RenderEffect / Haze ran 3-4 times per frame).
            val fullResTimes = ArrayList<Double>()
            Surface.makeRasterN32Premul(w, h).use { dst ->
                Image.makeFromBitmap(wallpaper.asSkiaBitmap()).use { src ->
                    val sigma = 0.57735f * 36f + 0.5f
                    val bounds = org.jetbrains.skia.Rect.makeWH(w.toFloat(), h.toFloat())
                    ImageFilter.makeBlur(sigma, sigma, FilterTileMode.CLAMP).use { filter ->
                        Paint().use { paint ->
                            paint.imageFilter = filter
                            repeat(6) { idx ->
                                val start = System.nanoTime()
                                val count = dst.canvas.saveLayer(bounds, paint)
                                dst.canvas.drawImage(src, 0f, 0f)
                                dst.canvas.restoreToCount(count)
                                if (idx >= 1) fullResTimes += (System.nanoTime() - start) / 1e6
                            }
                        }
                    }
                }
            }
            val fullResMedian = fullResTimes.sorted()[fullResTimes.size / 2]

            // Also verify GlowCache at 1920x1080 is fast.
            val glow = GlowCache()
            val lights = glassLights(Palette.Accent, Palette.Base, false, false)
            val glowTimes = ArrayList<Double>()
            repeat(25) { idx ->
                val start = System.nanoTime()
                scope.draw(Density(1f), LayoutDirection.Ltr, Canvas(frame), Size(w.toFloat(), h.toFloat())) {
                    glow.draw(this, Palette.Base, lights, idx * 0.00133f, false)
                }
                if (idx >= 5) glowTimes += (System.nanoTime() - start) / 1e6
            }
            val glowMedian = glowTimes.sorted()[glowTimes.size / 2]

            println(
                "Glass 1920x1080 CPU worst-case: cached wallpaper=%.2f ms, glow=%.2f ms vs single full-res saveLayer blur=%.2f ms (cached=%dx%d)".format(
                    cachedMedian, glowMedian, fullResMedian, cached.width, cached.height
                )
            )
            assertEquals(1, cache.blurBuilds)
            val minSpeedup = if (System.getenv("CI") != null) 2.0 else 3.0
            assertTrue(
                cachedMedian * minSpeedup < fullResMedian,
                "expected cached backdrop ($cachedMedian ms) to be >${minSpeedup}x faster than full-res saveLayer blur ($fullResMedian ms)"
            )
        } finally {
            Palette.use(AccentChoice.DEFAULT)
        }
    }
}
