package com.exo.musicplayer.ui.theme

import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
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

    fun drawMode(scope: DrawScope, mode: ReactiveMode, t: Float, color: Color, pulse: Pulse) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val shader = when (mode) {
                ReactiveMode.ENSO -> ensoShader
                ReactiveMode.ECLIPSE -> eclipseShader
                ReactiveMode.HEX_GRID -> hexGridShader
                ReactiveMode.NEON_HORIZON -> neonHorizonShader
                else -> null
            }
            if (shader != null && scope.size.width > 0f && scope.size.height > 0f) {
                drawAgsl(scope, shader, t, color, pulse)
                return
            }
        }
        drawFallback(scope, mode, t, color, pulse)
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun drawAgsl(scope: DrawScope, shader: RuntimeShader, t: Float, color: Color, pulse: Pulse) {
        val secondary = lerp(color, Color(0xFF22D3EE), 0.45f)
        val tertiary = lerp(color, Color(0xFFEC4899), 0.50f)
        shader.setFloatUniform("iResolution", scope.size.width.coerceAtLeast(1f), scope.size.height.coerceAtLeast(1f))
        shader.setFloatUniform("iTime", t)
        shader.setFloatUniform("iBass", pulse.punch.coerceAtLeast(pulse.bass).coerceIn(0f, 1.5f))
        shader.setFloatUniform("iMid", pulse.mid.coerceIn(0f, 1.5f))
        shader.setFloatUniform("iTreble", pulse.treble.coerceIn(0f, 1.5f))
        shader.setFloatUniform("iKick", pulse.kick.coerceIn(0f, 1.5f))
        shader.setFloatUniform("iEnergy", pulse.energy.coerceIn(0f, 1.5f))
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
    private fun drawFallback(scope: DrawScope, mode: ReactiveMode, t: Float, color: Color, pulse: Pulse) = with(scope) {
        val w = size.width
        val h = size.height
        val centre = Offset(w * 0.5f, h * 0.45f)
        val radius = min(w, h) * 0.28f * (1f + pulse.bass * 0.14f)
        val secondary = lerp(color, Color(0xFF22D3EE), 0.45f)
        when (mode) {
            ReactiveMode.ENSO -> {
                drawCircle(
                    color = color.copy(alpha = 0.34f + pulse.energy * 0.18f),
                    radius = radius,
                    center = centre,
                    style = Stroke(width = (8f + pulse.bass * 6f) * density)
                )
                drawCircle(
                    color = secondary.copy(alpha = 0.22f + pulse.kick * 0.2f),
                    radius = radius * (1.08f + pulse.kick * 0.15f),
                    center = centre,
                    style = Stroke(width = 2.5f * density)
                )
            }
            ReactiveMode.ECLIPSE -> {
                drawCircle(
                    brush = Brush.radialGradient(
                        0.55f to Color.Transparent,
                        0.72f to color.copy(alpha = 0.42f + pulse.energy * 0.2f),
                        1f to Color.Transparent,
                        center = centre,
                        radius = radius * 1.45f
                    ),
                    radius = radius * 1.45f,
                    center = centre
                )
                drawCircle(
                    color = Color.White.copy(alpha = 0.55f + pulse.kick * 0.3f),
                    radius = radius * 0.78f,
                    center = centre,
                    style = Stroke(width = (2f + pulse.kick * 2f) * density)
                )
            }
            ReactiveMode.HEX_GRID -> {
                val step = 42f * density
                var y = (t * 14f) % step
                while (y < h) {
                    drawLine(color.copy(alpha = 0.14f + pulse.mid * 0.12f), Offset(0f, y), Offset(w, y), 1f * density)
                    y += step
                }
                var x = 0f
                while (x < w) {
                    drawLine(secondary.copy(alpha = 0.10f + pulse.bass * 0.14f), Offset(x, 0f), Offset(x, h), 1f * density)
                    x += step
                }
            }
            ReactiveMode.NEON_HORIZON -> {
                val horizon = h * 0.52f
                drawLine(color.copy(alpha = 0.45f + pulse.kick * 0.3f), Offset(0f, horizon), Offset(w, horizon), 2f * density)
                val rows = 8
                for (i in 1..rows) {
                    val p = (i.toFloat() / rows + (t * 0.35f) % (1f / rows)).coerceIn(0f, 1f)
                    val y = horizon + p * p * (h - horizon)
                    drawLine(secondary.copy(alpha = 0.18f + pulse.mid * 0.18f), Offset(0f, y), Offset(w, y), 1.2f * density)
                }
                val spokes = 7
                for (s in -spokes..spokes) {
                    val bx = w * 0.5f + s * w * 0.18f
                    drawLine(color.copy(alpha = 0.15f + pulse.bass * 0.15f), Offset(w * 0.5f, horizon), Offset(bx, h), 1f * density)
                }
            }
            else -> Unit
        }
    }

    private const val ENSO_AGSL = """
uniform float2 iResolution;
uniform float iTime;
uniform float iBass;
uniform float iMid;
uniform float iTreble;
uniform float iKick;
uniform float iEnergy;
uniform float3 c1;
uniform float3 c2;
uniform float3 c3;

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

    float cycle = 10.0;
    float idx = floor(iTime / cycle);
    float ct = iTime - idx * cycle;
    float drawFrac = clamp(ct / 2.2, 0.0, 1.0);
    float head = drawFrac * drawFrac * (3.0 - 2.0 * drawFrac) * 0.65 + drawFrac * 0.35;
    float life = (ct > 7.4 ? exp(-(ct - 7.4) * 1.4) : 1.0) * smoothstep(0.0, 0.08, ct);

    float seedA = hash(float2(idx, 1.7));
    float seedB = hash(float2(idx, 5.3));
    float radius = 0.58 + 0.08 * seedB + iBass * 0.04;
    float startAngle = seedA * 6.2831853;
    float sweep = 6.2831853 * (0.85 + 0.10 * seedB);

    float r = length(p);
    float ang = atan(p.y, p.x);
    float along = mod(startAngle - ang + 12.56637, 6.2831853) / sweep;
    float wobble = 1.0 + 0.025 * sin(along * 5.0 + seedA * 6.0) - 0.045 * along;
    float centreLine = radius * wobble;

    float pressure = 0.72 + iBass * 0.55;
    float taper = (0.75 + 0.25 * smoothstep(0.0, 0.06, along)) * (1.0 - 0.55 * smoothstep(0.6, 1.0, along));
    float halfWidth = 0.075 * pressure * taper;
    float across = (r - centreLine) / max(halfWidth, 0.001);

    float threads = 9.0;
    float lane = (across * 0.5 + 0.5) * threads + (noise(float2(along * 3.0, idx * 4.0)) - 0.5) * 0.55;
    float tIdx = floor(lane);
    float f = fract(lane);
    float bristle = exp(-pow((f - 0.5) / 0.18, 2.0));
    float dryness = smoothstep(0.22, 1.0, along) * 0.58;
    float wet = smoothstep(dryness - 0.05, dryness + 0.22, noise(float2(tIdx * 3.1 + idx * 9.0, along * 6.0)) + 0.36);
    float edgeMask = 1.0 - smoothstep(0.85, 1.02, abs(across));

    float drawn = step(along, head) * step(along, 1.0);
    float tip = exp(-pow((along - head) / 0.02, 2.0)) * step(ct, 2.35);

    float rippleR = centreLine + (0.08 + 0.28 * (1.0 - iKick));
    float ripple = exp(-pow((r - rippleR) / 0.02, 2.0)) * iKick * 0.55;

    float stroke = (bristle * wet * edgeMask * drawn * (0.45 + 0.55 * iEnergy) + tip * edgeMask * 0.85) * life;
    float halo = exp(-abs(r - centreLine) * 14.0) * drawn * life * (0.14 + 0.18 * iBass);

    float3 col = mix(mix(c2, c1, clamp(along, 0.0, 1.0)), c3, clamp(tIdx / threads, 0.0, 1.0));
    float alpha = clamp((stroke * 0.44 + halo * 0.35 + ripple * 0.30) * (0.68 + 0.32 * iMid + 0.25 * iTreble), 0.0, 0.54);
    return half4(half3(col) * half(alpha), half(alpha));
}
"""

    private const val ECLIPSE_AGSL = """
uniform float2 iResolution;
uniform float iTime;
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
        p = p * 2.05 + float2(1.7, 3.2);
        a *= 0.5;
    }
    return v;
}

half4 main(float2 fragCoord) {
    float minSide = max(min(iResolution.x, iResolution.y), 1.0);
    float2 p = (fragCoord - float2(iResolution.x * 0.5, iResolution.y * 0.44)) / (minSide * 0.5);

    float r = length(p);
    float ang = atan(p.y, p.x);
    float moonR = 0.44 + iBass * 0.03;
    float height = max(r - moonR, 0.0);

    float drift = iTime * 0.22;
    float streamers = fbm(float2(ang * 3.0 + 0.25 * sin(drift * 2.5), height * 1.4 - drift)) * 0.65
                    + noise(float2(ang * 9.0, height * 2.2 - drift * 1.8)) * 0.35;

    float outside = smoothstep(moonR - 0.012, moonR + 0.015, r);
    float corona = exp(-height * (4.0 - iBass * 1.3)) * (0.45 + 0.85 * streamers) * outside;
    float rim = exp(-pow((r - moonR) / (0.014 + iKick * 0.012), 2.0));

    float beadAng = ang + 0.75 + 0.15 * sin(iTime * 0.4);
    float bead = exp(-pow(sin(beadAng * 0.5), 2.0) * 32.0) * exp(-pow((r - moonR) / 0.032, 2.0)) * (0.35 + iKick * 1.2);

    float3 col = mix(c1, c2, clamp(height * 1.8, 0.0, 1.0));
    col = mix(col, float3(1.0, 0.98, 0.94), clamp(rim * 0.65 + bead * 0.85, 0.0, 1.0));

    float alpha = clamp((corona * (0.30 + 0.24 * iEnergy) + rim * (0.28 + 0.22 * iMid) + bead * 0.32), 0.0, 0.50);
    return half4(half3(col) * half(alpha), half(alpha));
}
"""

    private const val HEX_GRID_AGSL = """
uniform float2 iResolution;
uniform float iTime;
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
    return max(dot(p, normalize(float2(1.0, 1.73205))), p.x);
}

float4 hexCoords(float2 uv) {
    float2 r = float2(1.0, 1.73205);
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
    float2 uv = (fragCoord - iResolution * 0.5) / scale;
    uv.y += iTime * 0.14;

    float4 hc = hexCoords(uv);
    float d = 0.5 - hexDist(hc.xy);
    float edge = smoothstep(0.065, 0.0, d);

    float cellSeed = hash(floor(hc.zw * 2.0));
    float distFromCenter = length(hc.zw) * 0.16;
    float wave = sin(distFromCenter * 6.0 - iTime * 2.4) * 0.5 + 0.5;
    float cellPulse = smoothstep(0.45, 1.0, wave * (0.4 + 0.6 * cellSeed)) * (0.35 + 0.65 * iBass + 0.5 * iKick);

    float3 col = mix(c1, c2, clamp(cellSeed, 0.0, 1.0));
    col = mix(col, c3, clamp(iKick * 0.6 + iTreble * 0.35, 0.0, 1.0));

    float fillGlow = smoothstep(0.0, 0.35, d) * cellPulse * 0.14;
    float lineGlow = edge * (0.15 + 0.24 * cellPulse + 0.16 * iMid);
    float alpha = clamp((lineGlow + fillGlow) * (0.68 + 0.32 * iEnergy), 0.0, 0.40);
    return half4(half3(col) * half(alpha), half(alpha));
}
"""

    private const val NEON_HORIZON_AGSL = """
uniform float2 iResolution;
uniform float iTime;
uniform float iBass;
uniform float iMid;
uniform float iTreble;
uniform float iKick;
uniform float iEnergy;
uniform float3 c1;
uniform float3 c2;
uniform float3 c3;

half4 main(float2 fragCoord) {
    float nx = fragCoord.x / max(iResolution.x, 1.0) * 2.0 - 1.0;
    float ny = 1.0 - fragCoord.y / max(iResolution.y, 1.0);
    float horizon = 0.48;

    float horizonDist = abs(ny - horizon);
    float horizonGlow = exp(-horizonDist * (9.5 - iBass * 3.0)) * (0.28 + 0.25 * iBass + 0.25 * iKick);

    float aspect = iResolution.x / max(iResolution.y, 1.0);
    float2 sunPos = float2(nx * aspect, ny - (horizon + 0.14));
    float sunR = length(sunPos);
    float sunDisc = smoothstep(0.24 + iBass * 0.025, 0.21, sunR) * step(horizon, ny);
    float sunBands = 0.72 + 0.28 * smoothstep(-0.2, 0.2, sin((ny - horizon) * 85.0 - iTime * 1.2));
    float sun = sunDisc * sunBands * 0.24;

    float grid = 0.0;
    if (ny < horizon) {
        float depth = 1.0 / max(horizon - ny, 0.015);
        float gx = nx * depth * 0.85;
        float gz = depth * 0.45 + iTime * (1.2 + iEnergy * 1.4);

        float lineX = abs(fract(gx + 0.5) - 0.5);
        float lineZ = abs(fract(gz + 0.5) - 0.5);
        float width = clamp(0.02 + 0.008 * depth, 0.015, 0.12);
        float lx = smoothstep(width, 0.0, lineX);
        float lz = smoothstep(width, 0.0, lineZ);
        float fade = smoothstep(0.0, 0.18, horizon - ny) * exp(-depth * 0.06);
        grid = max(lx, lz) * fade * (0.28 + 0.35 * iMid + 0.30 * iKick);
    }

    float3 col = mix(c1, c3, clamp(sun * 2.5 + horizonGlow, 0.0, 1.0));
    col = mix(col, c2, clamp(grid * 1.6, 0.0, 1.0));

    float alpha = clamp((horizonGlow + sun + grid) * (0.72 + 0.28 * iEnergy), 0.0, 0.44);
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
    float sweep = exp(-pow((uv.x - 0.32 - uv.y * 0.18) / 0.36, 2.0)) * (1.0 - uv.y) * (iIsDark > 0.5 ? 0.07 : 0.10);
    float edgeDisp = pow(abs(uv.x - 0.5) * 2.0, 3.0) * 0.06;

    float3 col = mix(float3(1.0, 1.0, 1.0), iAccent, clamp(0.28 + edgeDisp * 4.0, 0.0, 0.7));
    float alpha = clamp(topBevel + sweep + edgeDisp, 0.0, 0.30);
    return half4(half3(col) * half(alpha), half(alpha));
}
"""
}
