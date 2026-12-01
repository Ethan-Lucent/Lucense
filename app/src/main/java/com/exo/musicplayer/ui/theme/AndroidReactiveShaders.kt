package com.exo.musicplayer.ui.theme

import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Android 13+ (API 33) AGSL reactive backdrop shaders adapted from Lucent by
 * Joshua Davidson (github.com/joshuadav86/Lucid, MIT License), with lightweight
 * Compose Canvas fallbacks for Android 7–12.
 *
 * All four are seamless across 360°, dithered against dark-theme banding, and
 * driven by monotonic [Pulse.travel] + beat [Pulse.latestRingAge] so scrolling
 * never glitches backwards and beat ripples expand cleanly outward.
 *
 * Also supplies a zero-blur AGSL refractive bevel sheen for the MiniPlayer.
 */
internal object AndroidReactiveShaders {

    private val ensoShader: RuntimeShader? by lazy { compile(ENSO_AGSL) }
    private val eclipseShader: RuntimeShader? by lazy { compile(ECLIPSE_AGSL) }
    private val hexGridShader: RuntimeShader? by lazy { compile(HEX_GRID_AGSL) }
    private val neonHorizonShader: RuntimeShader? by lazy { compile(NEON_HORIZON_AGSL) }
    private val miniPlayerGlassShader: RuntimeShader? by lazy { compile(MINI_PLAYER_REFRACTIVE_AGSL) }

    private fun compile(source: String): RuntimeShader? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
        return runCatching { compileApi33(source) }.getOrNull()
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun compileApi33(source: String): RuntimeShader = RuntimeShader(source)

    fun drawMode(scope: DrawScope, mode: ReactiveMode, t: Float, color: Color, pulse: Pulse, intensity: Float = 1f) {
        val gain = intensity.coerceIn(0.45f, 1.6f)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val shader = when (mode) {
                ReactiveMode.ENSO -> ensoShader
                ReactiveMode.ECLIPSE -> eclipseShader
                ReactiveMode.HEX_GRID -> hexGridShader
                ReactiveMode.NEON_HORIZON -> neonHorizonShader
                else -> null
            }
            if (shader != null && scope.size.width > 0f && scope.size.height > 0f) {
                val minimal = mode == ReactiveMode.ENSO || mode == ReactiveMode.ECLIPSE
                drawAgsl(scope, shader, t, color, pulse, minimal, gain)
                return
            }
        }
        drawFallback(scope, mode, t, color, pulse, gain)
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun drawAgsl(
        scope: DrawScope,
        shader: RuntimeShader,
        t: Float,
        color: Color,
        pulse: Pulse,
        minimalPalette: Boolean,
        intensity: Float
    ) {
        val drive = 0.5f + 0.5f * intensity
        val secondary = if (minimalPalette) {
            lerp(color, Color(0xFFFFE6B8), 0.38f)
        } else {
            lerp(color, Color(0xFF22D3EE), 0.45f)
        }
        val tertiary = if (minimalPalette) {
            lerp(color, Color(0xFF818CF8), 0.30f)
        } else {
            lerp(color, Color(0xFFEC4899), 0.48f)
        }
        shader.setFloatUniform("iResolution", scope.size.width.coerceAtLeast(1f), scope.size.height.coerceAtLeast(1f))
        shader.setFloatUniform("iTime", t)
        shader.setFloatUniform("iTravel", pulse.travel.coerceAtLeast(0f))
        shader.setFloatUniform("iRingAge", pulse.latestRingAge(t))
        shader.setFloatUniform("iIntensity", intensity)
        shader.setFloatUniform("iBass", (pulse.punch.coerceAtLeast(pulse.bass) * drive).coerceIn(0f, 1.5f))
        shader.setFloatUniform("iMid", (pulse.mid * drive).coerceIn(0f, 1.5f))
        shader.setFloatUniform("iTreble", (pulse.treble * drive).coerceIn(0f, 1.5f))
        shader.setFloatUniform("iKick", (pulse.kick * drive).coerceIn(0f, 1.5f))
        shader.setFloatUniform("iEnergy", (pulse.energy * drive).coerceIn(0f, 1.5f))
        shader.setFloatUniform("c1", color.red, color.green, color.blue)
        shader.setFloatUniform("c2", secondary.red, secondary.green, secondary.blue)
        shader.setFloatUniform("c3", tertiary.red, tertiary.green, tertiary.blue)
        scope.drawRect(ShaderBrush(shader))
    }

    /** Crisp optical glass rim & specular sheen for MiniPlayer (API 33+ AGSL, zero blur pass). */
    fun miniPlayerRefractiveBrush(
        width: Float,
        height: Float,
        accent: Color,
        isDark: Boolean
    ): Brush {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val shader = miniPlayerGlassShader
            if (shader != null && width > 0f && height > 0f) {
                return buildMiniPlayerBrushApi33(shader, width, height, accent, isDark)
            }
        }
        val rim = if (isDark) Color.White.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.22f)
        return Brush.verticalGradient(
            0f to rim,
            0.18f to accent.copy(alpha = if (isDark) 0.06f else 0.04f),
            1f to Color.Transparent
        )
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun buildMiniPlayerBrushApi33(
        shader: RuntimeShader,
        width: Float,
        height: Float,
        accent: Color,
        isDark: Boolean
    ): ShaderBrush {
        shader.setFloatUniform("iResolution", width, height)
        shader.setFloatUniform("iAccent", accent.red, accent.green, accent.blue)
        shader.setFloatUniform("iIsDark", if (isDark) 1f else 0f)
        return ShaderBrush(shader)
    }

    /** Clean Compose Canvas fallback for Android 7–12 where RuntimeShader isn't available. */
    private fun drawFallback(scope: DrawScope, mode: ReactiveMode, t: Float, color: Color, pulse: Pulse, intensity: Float = 1f) = with(scope) {
        val w = size.width
        val h = size.height
        val centre = Offset(w * 0.5f, h * 0.44f)
        val radius = min(w, h) * 0.28f * (1f + pulse.bass * 0.12f * intensity)
        val warm = lerp(color, Color(0xFFFFE6B8), 0.38f)
        val cyan = lerp(color, Color(0xFF22D3EE), 0.45f)
        val pink = lerp(color, Color(0xFFEC4899), 0.48f)
        val ringAge = pulse.latestRingAge(t)
        when (mode) {
            ReactiveMode.ENSO -> {
                val sweep = 305f * ((t % 10.5f) / 2.4f).coerceIn(0.05f, 1f)
                val startDeg = ((t / 10.5f).toInt() * 73f + t * 4f) % 360f
                val box = androidx.compose.ui.geometry.Size(radius * 2f, radius * 2f)
                val tl = Offset(centre.x - radius, centre.y - radius)
                drawArc(
                    color = color.copy(alpha = ((0.34f + pulse.energy * 0.18f) * intensity).coerceAtMost(0.68f)),
                    startAngle = startDeg,
                    sweepAngle = sweep,
                    useCenter = false,
                    topLeft = tl,
                    size = box,
                    style = Stroke(width = (9f + pulse.bass * 6f) * density, cap = StrokeCap.Round)
                )
                drawArc(
                    color = warm.copy(alpha = 0.22f + pulse.mid * 0.16f),
                    startAngle = startDeg + 8f,
                    sweepAngle = sweep * 0.92f,
                    useCenter = false,
                    topLeft = tl,
                    size = box,
                    style = Stroke(width = 3f * density, cap = StrokeCap.Round)
                )
                if (ringAge in 0f..1.2f) {
                    val rp = ringAge / 1.2f
                    val fade = (1f - rp) * (1f - rp)
                    drawCircle(
                        color = warm.copy(alpha = 0.38f * fade),
                        radius = radius * (1.05f + rp * 0.75f),
                        center = centre,
                        style = Stroke(width = 2.2f * density)
                    )
                }
            }
            ReactiveMode.ECLIPSE -> {
                drawCircle(
                    brush = Brush.radialGradient(
                        0.52f to Color.Transparent,
                        0.70f to color.copy(alpha = 0.44f + pulse.energy * 0.2f),
                        0.86f to warm.copy(alpha = 0.16f + pulse.bass * 0.12f),
                        1f to Color.Transparent,
                        center = centre,
                        radius = radius * 1.55f
                    ),
                    radius = radius * 1.55f,
                    center = centre
                )
                drawCircle(
                    color = warm.copy(alpha = 0.58f + pulse.kick * 0.3f),
                    radius = radius * 0.78f,
                    center = centre,
                    style = Stroke(width = (2f + pulse.kick * 2f) * density)
                )
                // Diamond bead along upper-right rim.
                val bx = centre.x + cos(-0.72) * radius * 0.78f
                val by = centre.y + sin(-0.72) * radius * 0.78f
                drawCircle(
                    color = Color.White.copy(alpha = 0.45f + pulse.kick * 0.45f),
                    radius = (3.5f + pulse.kick * 3.5f) * density,
                    center = Offset(bx.toFloat(), by.toFloat())
                )
            }
            ReactiveMode.HEX_GRID -> {
                val r = 28f * density
                val dx = r * 1.732f
                val dy = r * 1.5f
                val scroll = ((t * 14f + pulse.travel * 180f) % (dy * 2f))
                var row = -2
                var y = -dy * 2f + scroll
                while (y < h + dy) {
                    val xOff = if (row % 2 == 0) 0f else dx * 0.5f
                    var x = -dx + xOff
                    while (x < w + dx) {
                        val alpha = (0.10f + pulse.mid * 0.10f + pulse.kick * 0.08f).coerceAtMost(0.32f)
                        drawCircle(
                            color = if ((row + (x / dx).toInt()) % 2 == 0) color.copy(alpha = alpha) else cyan.copy(alpha = alpha),
                            radius = r * 0.82f,
                            center = Offset(x, y),
                            style = Stroke(width = 1f * density)
                        )
                        x += dx
                    }
                    y += dy
                    row++
                }
            }
            ReactiveMode.NEON_HORIZON -> {
                val horizon = h * 0.50f
                // Retro sun glow above horizon.
                val sunCenter = Offset(w * 0.5f, horizon - min(w, h) * 0.10f)
                val sunR = min(w, h) * 0.18f * (1f + pulse.bass * 0.08f)
                drawCircle(
                    brush = Brush.verticalGradient(
                        0f to warm.copy(alpha = 0.28f),
                        1f to pink.copy(alpha = 0.22f),
                        startY = sunCenter.y - sunR,
                        endY = horizon
                    ),
                    radius = sunR,
                    center = sunCenter
                )
                drawLine(pink.copy(alpha = 0.48f + pulse.kick * 0.3f), Offset(0f, horizon), Offset(w, horizon), 2f * density)
                val rows = 8
                val phase = ((t * 0.35f + pulse.travel * 3.5f) % (1f / rows))
                for (i in 1..rows) {
                    val p = (i.toFloat() / rows + phase).coerceIn(0f, 1f)
                    val y = horizon + p * p * (h - horizon)
                    drawLine(cyan.copy(alpha = (0.16f + pulse.mid * 0.18f) * p), Offset(0f, y), Offset(w, y), 1.2f * density)
                }
                val spokes = 7
                for (s in -spokes..spokes) {
                    val bx = w * 0.5f + s * w * 0.18f
                    drawLine(color.copy(alpha = 0.14f + pulse.bass * 0.14f), Offset(w * 0.5f, horizon), Offset(bx, h), 1f * density)
                }
            }
            else -> Unit
        }
    }

    private const val ENSO_AGSL = """
uniform float2 iResolution;
uniform float iTime;
uniform float iTravel;
uniform float iRingAge;
uniform float iIntensity;
uniform float iBass;
uniform float iMid;
uniform float iTreble;
uniform float iKick;
uniform float iEnergy;
uniform float3 c1;
uniform float3 c2;
uniform float3 c3;

float sq(float x) { return x * x; }

float hash(float2 p) {
    p = fract(p * float2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}

float noise(float2 p) {
    float2 i = floor(p);
    float2 f = fract(p);
    float2 u = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(i), hash(i + float2(1.0, 0.0)), u.x),
               mix(hash(i + float2(0.0, 1.0)), hash(i + float2(1.0, 1.0)), u.x), u.y);
}

half4 main(float2 fragCoord) {
    float minSide = max(min(iResolution.x, iResolution.y), 1.0);
    float2 p = (fragCoord - float2(iResolution.x * 0.5, iResolution.y * 0.44)) / (minSide * 0.5);

    float cycle = 10.5;
    float idx = floor(iTime / cycle);
    float ct = iTime - idx * cycle;
    float drawFrac = clamp(ct / 2.4, 0.0, 1.0);
    float head = drawFrac * drawFrac * (3.0 - 2.0 * drawFrac) * 0.70 + drawFrac * 0.30;
    float life = smoothstep(0.0, 0.25, ct) * (1.0 - smoothstep(7.8, 10.2, ct));

    float seedA = hash(float2(idx, 1.7));
    float seedB = hash(float2(idx, 5.3));
    float radius = 0.57 + 0.07 * seedB + iBass * 0.045 + iKick * 0.015;
    float startAngle = seedA * 6.2831853 + iTime * 0.03;
    float sweep = 6.2831853 * (0.84 + 0.10 * seedB);

    float r = length(p);
    float ang = atan(p.y, p.x);
    float along = mod(startAngle - ang + 12.56637, 6.2831853) / sweep;
    float wobble = 1.0 + 0.022 * sin(along * 5.0 + seedA * 6.0) - 0.038 * along;
    float centreLine = radius * wobble;

    float pressure = 0.74 + iBass * 0.52 + iKick * 0.18;
    float taper = (0.72 + 0.28 * smoothstep(0.0, 0.08, along)) * (1.0 - 0.58 * smoothstep(0.62, 1.0, along));
    float halfWidth = 0.072 * pressure * taper;
    float across = (r - centreLine) / max(halfWidth, 0.001);

    float threads = 11.0;
    float lane = (across * 0.5 + 0.5) * threads + (noise(float2(along * 3.2, idx * 4.0)) - 0.5) * 0.55;
    float tIdx = floor(lane);
    float f = fract(lane);
    float bristle = exp(-sq((f - 0.5) / 0.20));
    float dryness = smoothstep(0.24, 1.0, along) * 0.54;
    float wet = smoothstep(dryness - 0.06, dryness + 0.24, noise(float2(tIdx * 3.1 + idx * 9.0, along * 5.8)) + 0.38);
    float edgeMask = 1.0 - smoothstep(0.78, 1.04, abs(across));

    float drawn = smoothstep(0.0, 0.035, along) * (1.0 - smoothstep(head - 0.025, head + 0.015, along))
                * (1.0 - smoothstep(0.96, 1.02, along));
    float tip = exp(-sq((along - head) / 0.022)) * (1.0 - smoothstep(2.2, 2.6, ct)) * smoothstep(0.0, 0.15, ct);

    float ripple = 0.0;
    if (iRingAge >= 0.0 && iRingAge < 1.2) {
        float rp = iRingAge / 1.2;
        float rippleR = radius + 0.04 + rp * 0.44;
        float rippleFade = (1.0 - rp) * (1.0 - rp);
        ripple = exp(-sq((r - rippleR) / (0.015 + rp * 0.018))) * rippleFade * 0.65;
    }

    float stroke = (bristle * wet * edgeMask * drawn * (0.52 + 0.48 * iEnergy) + tip * edgeMask * 0.75) * life;
    float halo = exp(-abs(r - centreLine) * 12.0) * drawn * life * (0.15 + 0.20 * iBass);
    float ambientRing = exp(-abs(r - radius) * 26.0) * 0.07 * (0.6 + 0.4 * sin(iTime * 0.8));

    float3 col = mix(mix(c1, c2, clamp(along * 0.85, 0.0, 1.0)), c3, clamp(tIdx / threads * 0.55, 0.0, 1.0));
    col = mix(col, c2, clamp(tip * 0.7 + ripple * 0.6, 0.0, 1.0));

    float alpha = clamp((stroke * 0.46 + halo * 0.35 + ripple * 0.36 + ambientRing) * (0.68 + 0.32 * iMid + 0.20 * iTreble) * iIntensity, 0.0, 0.66);
    float dither = (hash(fragCoord + fract(iTime * 11.0)) - 0.5) / 255.0;
    alpha = clamp(alpha + dither, 0.0, 0.68);
    return half4(half3(col) * half(alpha), half(alpha));
}
"""

    private const val ECLIPSE_AGSL = """
uniform float2 iResolution;
uniform float iTime;
uniform float iTravel;
uniform float iRingAge;
uniform float iIntensity;
uniform float iBass;
uniform float iMid;
uniform float iTreble;
uniform float iKick;
uniform float iEnergy;
uniform float3 c1;
uniform float3 c2;
uniform float3 c3;

float sq(float x) { return x * x; }

float hash(float2 p) {
    p = fract(p * float2(127.1, 311.7));
    p += dot(p, p + 34.12);
    return fract(p.x * p.y);
}

float noise(float2 p) {
    float2 i = floor(p);
    float2 f = fract(p);
    float2 u = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(i), hash(i + float2(1.0, 0.0)), u.x),
               mix(hash(i + float2(0.0, 1.0)), hash(i + float2(1.0, 1.0)), u.x), u.y);
}

float fbm(float2 p) {
    float v = 0.0;
    float a = 0.5;
    for (int i = 0; i < 3; i++) {
        v += a * noise(p);
        p = p * 2.04 + float2(1.7, 3.2);
        a *= 0.5;
    }
    return v;
}

half4 main(float2 fragCoord) {
    float minSide = max(min(iResolution.x, iResolution.y), 1.0);
    float2 p = (fragCoord - float2(iResolution.x * 0.5, iResolution.y * 0.44)) / (minSide * 0.5);

    float r = length(p);
    float ang = atan(p.y, p.x);
    float2 dir = p / max(r, 0.0001);

    float moonR = 0.43 + iBass * 0.03 + iKick * 0.012;
    float height = max(r - moonR, 0.0);

    float drift = iTime * 0.18 + iTravel * 1.4;
    float rot = drift * 0.25;
    float cr = cos(rot);
    float sr = sin(rot);
    float2 rdir = float2(dir.x * cr - dir.y * sr, dir.x * sr + dir.y * cr);

    float streamers = fbm(rdir * (2.6 + height * 1.2) - float2(drift * 0.35, -drift * 0.22)) * 0.62
                    + noise(rdir * (6.8 - height * 0.8) + float2(-drift * 0.55, drift * 0.42)) * 0.38;
    float rays = 0.72 + 0.28 * sin(ang * 9.0 + drift * 0.7) * sin(ang * 4.0 - drift * 0.45);

    float outside = smoothstep(moonR - 0.010, moonR + 0.014, r);
    float corona = exp(-height * (3.8 - iBass * 1.3)) * (0.42 + 0.82 * streamers) * rays * outside;
    float rim = exp(-sq((r - moonR) / (0.013 + iKick * 0.011)));

    float shock = 0.0;
    if (iRingAge >= 0.0 && iRingAge < 1.2) {
        float sp = iRingAge / 1.2;
        float shockR = moonR + 0.02 + sp * 0.52;
        float shockFade = (1.0 - sp) * (1.0 - sp);
        shock = exp(-sq((r - shockR) / (0.018 + sp * 0.024))) * shockFade * 0.42 * outside;
    }

    float beadAng1 = ang + 0.72 + 0.14 * sin(iTime * 0.35);
    float bead1 = exp(-sq(sin(beadAng1 * 0.5)) * 38.0) * exp(-sq((r - moonR) / 0.034)) * (0.42 + iKick * 1.25);
    float beadAng2 = ang - 2.35 - 0.10 * cos(iTime * 0.28);
    float bead2 = exp(-sq(sin(beadAng2 * 0.5)) * 52.0) * exp(-sq((r - moonR) / 0.024)) * (0.18 + iTreble * 0.55);

    float insideDisc = 1.0 - smoothstep(moonR - 0.014, moonR + 0.004, r);
    float earthshine = insideDisc * exp(-max(moonR - r, 0.0) * 14.0) * 0.08 * (0.6 + 0.4 * iEnergy);

    float3 col = mix(c1, c2, clamp(height * 1.65, 0.0, 1.0));
    col = mix(col, c3, clamp(height * 0.9 - 0.15, 0.0, 0.45));
    col = mix(col, float3(1.0, 0.98, 0.94), clamp(rim * 0.65 + (bead1 + bead2) * 0.85 + shock * 0.45, 0.0, 1.0));

    float alpha = clamp((corona * (0.30 + 0.24 * iEnergy) + rim * (0.30 + 0.22 * iMid) + (bead1 + bead2) * 0.34 + shock * 0.32 + earthshine) * iIntensity, 0.0, 0.66);
    float dither = (hash(fragCoord + fract(iTime * 9.0)) - 0.5) / 255.0;
    alpha = clamp(alpha + dither, 0.0, 0.68);
    return half4(half3(col) * half(alpha), half(alpha));
}
"""

    private const val HEX_GRID_AGSL = """
uniform float2 iResolution;
uniform float iTime;
uniform float iTravel;
uniform float iRingAge;
uniform float iIntensity;
uniform float iBass;
uniform float iMid;
uniform float iTreble;
uniform float iKick;
uniform float iEnergy;
uniform float3 c1;
uniform float3 c2;
uniform float3 c3;

float hexDist(float2 p) {
    p = abs(p);
    return max(dot(p, normalize(float2(1.0, 1.7320508))), p.x);
}

float4 hexCoords(float2 uv) {
    float2 r = float2(1.0, 1.7320508);
    float2 h = r * 0.5;
    float2 a = mod(uv, r) - h;
    float2 b = mod(uv - h, r) - h;
    float2 gv = dot(a, a) < dot(b, b) ? a : b;
    float2 id = uv - gv;
    return float4(gv.x, gv.y, id.x, id.y);
}

float hash(float2 p) {
    p = fract(p * float2(234.34, 435.345));
    p += dot(p, p + 34.23);
    return fract(p.x * p.y);
}

half4 main(float2 fragCoord) {
    float scale = max(min(iResolution.x, iResolution.y) / 9.0, 48.0);
    float2 centered = fragCoord - iResolution * 0.5;
    float2 uv = centered / scale;
    uv.y += iTime * 0.12 + iTravel * 1.8;

    float4 hc = hexCoords(uv);
    float d = 0.5 - hexDist(hc.xy);
    float fineEdge = smoothstep(0.038, 0.0, d);
    float softEdge = smoothstep(0.11, 0.0, d);

    float2 cellKey = floor(hc.zw * 2.0 + 0.5);
    float cellSeed = hash(cellKey);
    float screenDist = length(centered) / max(min(iResolution.x, iResolution.y) * 0.5, 1.0);
    float wave = sin(screenDist * 5.5 - iTime * 2.1 - iTravel * 6.0) * 0.5 + 0.5;
    float cellPulse = smoothstep(0.40, 1.0, wave * (0.45 + 0.55 * cellSeed)) * (0.32 + 0.62 * iBass + 0.45 * iKick);

    float ringWave = 0.0;
    if (iRingAge >= 0.0 && iRingAge < 1.2) {
        float rp = iRingAge / 1.2;
        float ringRadius = rp * 1.45;
        float ringFade = (1.0 - rp) * (1.0 - rp);
        float dr = (screenDist - ringRadius) / 0.14;
        ringWave = exp(-(dr * dr)) * ringFade;
    }

    float vignette = 1.0 - smoothstep(0.75, 1.75, screenDist) * 0.30;

    float3 col = mix(c1, c2, clamp(cellSeed, 0.0, 1.0));
    col = mix(col, c3, clamp(ringWave * 0.85 + iKick * 0.45 + iTreble * 0.30, 0.0, 1.0));

    float fillGlow = smoothstep(0.0, 0.32, d) * (cellPulse * 0.14 + ringWave * 0.18);
    float lineGlow = fineEdge * (0.16 + 0.24 * cellPulse + 0.28 * ringWave + 0.14 * iMid)
                   + softEdge * (0.06 + 0.12 * ringWave + 0.08 * iBass);
    float alpha = clamp((lineGlow + fillGlow) * vignette * (0.70 + 0.30 * iEnergy) * iIntensity, 0.0, 0.58);
    float dither = (hash(fragCoord + fract(iTime * 13.0)) - 0.5) / 255.0;
    alpha = clamp(alpha + dither, 0.0, 0.60);
    return half4(half3(col) * half(alpha), half(alpha));
}
"""

    private const val NEON_HORIZON_AGSL = """
uniform float2 iResolution;
uniform float iTime;
uniform float iTravel;
uniform float iRingAge;
uniform float iIntensity;
uniform float iBass;
uniform float iMid;
uniform float iTreble;
uniform float iKick;
uniform float iEnergy;
uniform float3 c1;
uniform float3 c2;
uniform float3 c3;

float hash(float2 p) {
    p = fract(p * float2(127.1, 311.7));
    p += dot(p, p + 34.12);
    return fract(p.x * p.y);
}

half4 main(float2 fragCoord) {
    float w = max(iResolution.x, 1.0);
    float h = max(iResolution.y, 1.0);
    float nx = fragCoord.x / w * 2.0 - 1.0;
    float ny = 1.0 - fragCoord.y / h;
    float horizon = 0.47;

    float horizonDist = abs(ny - horizon);
    float horizonGlow = exp(-horizonDist * (10.5 - iBass * 3.2)) * (0.28 + 0.24 * iBass + 0.26 * iKick);

    float aspect = w / h;
    float2 sunPos = float2(nx * 0.5 * aspect, ny - (horizon + 0.16));
    float sunR = length(sunPos);
    float sunRadius = 0.22 + iBass * 0.020 + iKick * 0.008;
    float sunDisc = smoothstep(sunRadius + 0.008, sunRadius - 0.008, sunR) * smoothstep(horizon - 0.004, horizon + 0.008, ny);
    float sunVisY = clamp((ny - horizon) / max(0.16 + sunRadius, 0.01), 0.0, 1.0);
    float sliceWave = sin((ny - horizon) * 165.0 - iTime * 0.85);
    float sliceCutoff = mix(0.42, -1.12, smoothstep(0.02, 0.56, sunVisY));
    float sunSlices = smoothstep(sliceCutoff - 0.16, sliceCutoff + 0.16, sliceWave);
    float sunHalo = exp(-max(sunR - sunRadius, 0.0) * 8.0) * smoothstep(horizon - 0.04, horizon + 0.06, ny) * (0.14 + 0.12 * iBass);
    float sun = sunDisc * mix(0.08, 1.0, sunSlices) * 0.36 + sunHalo;

    float ridge = (abs(sin(nx * 2.6 + 0.4)) * 0.055 + abs(sin(nx * 6.3 - 1.1)) * 0.024 + abs(cos(nx * 11.5)) * 0.010)
                * smoothstep(0.18, 0.62, abs(nx));
    float ridgeY = horizon + ridge;
    float ridgeGlow = exp(-abs(ny - ridgeY) * 110.0) * step(horizon - 0.002, ny) * (0.18 + 0.22 * iMid);
    float inMountain = step(horizon, ny) * (1.0 - smoothstep(ridgeY - 0.004, ridgeY + 0.004, ny));
    sun *= (1.0 - inMountain * 0.82);

    float grid = 0.0;
    float floorWave = 0.0;
    if (ny < horizon) {
        float below = max(horizon - ny, 0.014);
        float depth = 1.0 / below;
        float gx = nx * depth * 0.82;
        float gz = depth * 0.46 + iTime * 0.95 + iTravel * 14.0;

        float lineX = abs(fract(gx + 0.5) - 0.5);
        float lineZ = abs(fract(gz + 0.5) - 0.5);
        float fwX = abs(1.64 * depth / w) + abs(nx * 0.82 * depth * depth / h);
        float fwZ = abs(0.46 * depth * depth / h);
        float wx = clamp(0.018 + fwX * 0.85, 0.018, 0.24);
        float wz = clamp(0.022 + fwZ * 0.85, 0.022, 0.24);
        float lx = smoothstep(wx, 0.0, lineX) * smoothstep(0.52, 0.14, fwX);
        float lz = smoothstep(wz, 0.0, lineZ) * smoothstep(0.52, 0.14, fwZ);
        float horizonFade = smoothstep(0.0, 0.08, horizon - ny) * exp(-depth * 0.075);
        grid = max(lx, lz) * horizonFade * (0.30 + 0.34 * iMid + 0.26 * iKick);

        if (iRingAge >= 0.0 && iRingAge < 1.2) {
            float rp = iRingAge / 1.2;
            float waveY = horizon - rp * horizon;
            float waveFade = (1.0 - rp) * (1.0 - rp);
            float dw = (ny - waveY) / 0.045;
            floorWave = exp(-(dw * dw)) * waveFade * 0.28;
        }
    }

    float3 sunGrad = mix(c3, mix(c1, float3(1.0, 0.86, 0.55), 0.45), sunVisY);
    float3 col = mix(c1, sunGrad, clamp(sun * 2.4 + horizonGlow * 0.85, 0.0, 1.0));
    col = mix(col, c2, clamp(grid * 1.55 + ridgeGlow * 1.4 + floorWave * 1.6, 0.0, 1.0));

    float alpha = clamp((horizonGlow + sun + ridgeGlow + grid + floorWave) * (0.72 + 0.28 * iEnergy) * iIntensity, 0.0, 0.60);
    float dither = (hash(fragCoord + fract(iTime * 7.0)) - 0.5) / 255.0;
    alpha = clamp(alpha + dither, 0.0, 0.62);
    return half4(half3(col) * half(alpha), half(alpha));
}
"""

    private const val MINI_PLAYER_REFRACTIVE_AGSL = """
uniform float2 iResolution;
uniform float3 iAccent;
uniform float iIsDark;

half4 main(float2 fragCoord) {
    float2 uv = fragCoord / max(iResolution, float2(1.0));
    // Crisp top bevel specular + subtle lateral chromatic edge dispersion.
    float topBevel = exp(-fragCoord.y * 0.55) * (iIsDark > 0.5 ? 0.18 : 0.26);
    float sw = (uv.x - 0.32 - uv.y * 0.18) / 0.36;
    float sweep = exp(-(sw * sw)) * (1.0 - uv.y) * (iIsDark > 0.5 ? 0.07 : 0.10);
    float ex = abs(uv.x - 0.5) * 2.0;
    float edgeDisp = ex * ex * ex * 0.06;

    float3 col = mix(float3(1.0, 1.0, 1.0), iAccent, clamp(0.28 + edgeDisp * 4.0, 0.0, 0.7));
    float alpha = clamp(topBevel + sweep + edgeDisp, 0.0, 0.30);
    return half4(half3(col) * half(alpha), half(alpha));
}
"""
}
