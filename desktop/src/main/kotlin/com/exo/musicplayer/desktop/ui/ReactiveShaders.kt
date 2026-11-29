package com.exo.musicplayer.desktop.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import org.jetbrains.skia.RuntimeEffect
import org.jetbrains.skia.RuntimeShaderBuilder

/**
 * Lightweight 2D audio-reactive SkSL backdrop shaders adapted from
 * Lucent by Joshua Davidson (github.com/joshuadav86/Lucid, MIT License).
 *
 * All four are pure analytical 2D shaders (no raymarching loops, no extra
 * feedback FBOs) held to subtle alpha so library text and controls stay clear.
 */
internal class ReactiveSkslShader private constructor(effect: RuntimeEffect) {

    private val builder = RuntimeShaderBuilder(effect)

    fun brush(
        width: Float,
        height: Float,
        windowWidth: Float,
        offsetX: Float,
        time: Float,
        bass: Float,
        mid: Float,
        treble: Float,
        kick: Float,
        energy: Float,
        color: Color
    ): ShaderBrush {
        val secondary = lerp(color, Color(0xFF22D3EE), 0.45f)
        val tertiary = lerp(color, Color(0xFFEC4899), 0.50f)
        builder.uniform("iResolution", width.coerceAtLeast(1f), height.coerceAtLeast(1f))
        builder.uniform("iWindowWidth", windowWidth.coerceAtLeast(1f))
        builder.uniform("iOffsetX", offsetX)
        builder.uniform("iTime", time)
        builder.uniform("iBass", bass.coerceIn(0f, 1.5f))
        builder.uniform("iMid", mid.coerceIn(0f, 1.5f))
        builder.uniform("iTreble", treble.coerceIn(0f, 1.5f))
        builder.uniform("iKick", kick.coerceIn(0f, 1.5f))
        builder.uniform("iEnergy", energy.coerceIn(0f, 1.5f))
        builder.uniform("c1", color.red, color.green, color.blue)
        builder.uniform("c2", secondary.red, secondary.green, secondary.blue)
        builder.uniform("c3", tertiary.red, tertiary.green, tertiary.blue)
        return ShaderBrush(builder.makeShader())
    }

    companion object {
        val enso: ReactiveSkslShader? by lazy { compile(ENSO_SKSL) }
        val eclipse: ReactiveSkslShader? by lazy { compile(ECLIPSE_SKSL) }
        val hexGrid: ReactiveSkslShader? by lazy { compile(HEX_GRID_SKSL) }
        val neonHorizon: ReactiveSkslShader? by lazy { compile(NEON_HORIZON_SKSL) }

        private fun compile(source: String): ReactiveSkslShader? =
            runCatching { ReactiveSkslShader(RuntimeEffect.makeForShader(source)) }.getOrNull()
    }
}

internal fun DrawScope.reactiveSksl(
    shader: ReactiveSkslShader?,
    t: Float,
    color: Color,
    pulse: Pulse,
    place: Placement
) {
    if (shader == null || size.width <= 0f || size.height <= 0f) return
    val windowWidth = if (place.width > 0f) place.width else size.width
    val brush = shader.brush(
        width = size.width,
        height = size.height,
        windowWidth = windowWidth,
        offsetX = place.x,
        time = t,
        bass = pulse.punch.coerceAtLeast(pulse.bass),
        mid = pulse.mid,
        treble = pulse.treble,
        kick = pulse.kick,
        energy = pulse.energy,
        color = color
    )
    drawRect(brush)
}

/**
 * Minimal: Enso (adapted from Lucent's Enso.hlsl, MIT).
 * A luminous zen brush circle swept across the backdrop with fine glowing
 * bristle threads that widen with the bass and send echo ripples on each beat.
 */
private const val ENSO_SKSL = """
uniform float2 iResolution;
uniform float iWindowWidth;
uniform float iOffsetX;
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
    float2 p = (fragCoord - iResolution * 0.5) / (minSide * 0.5);

    float cycle = 10.0;
    float idx = floor(iTime / cycle);
    float ct = iTime - idx * cycle;
    float drawFrac = clamp(ct / 2.2, 0.0, 1.0);
    float head = drawFrac * drawFrac * (3.0 - 2.0 * drawFrac) * 0.65 + drawFrac * 0.35;
    float life = (ct > 7.4 ? exp(-(ct - 7.4) * 1.4) : 1.0) * smoothstep(0.0, 0.08, ct);

    float seedA = hash(float2(idx, 1.7));
    float seedB = hash(float2(idx, 5.3));
    float radius = 0.56 + 0.08 * seedB + iBass * 0.035;
    float startAngle = seedA * 6.2831853;
    float sweep = 6.2831853 * (0.85 + 0.10 * seedB);

    float r = length(p);
    float ang = atan(p.y, p.x);
    float along = mod(startAngle - ang + 12.56637, 6.2831853) / sweep;
    float wobble = 1.0 + 0.025 * sin(along * 5.0 + seedA * 6.0) - 0.045 * along;
    float centreLine = radius * wobble;

    float pressure = 0.72 + iBass * 0.55;
    float taper = (0.75 + 0.25 * smoothstep(0.0, 0.06, along)) * (1.0 - 0.55 * smoothstep(0.6, 1.0, along));
    float halfWidth = 0.072 * pressure * taper;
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

    // Echo ripple expanding outward on beats.
    float rippleR = centreLine + (0.08 + 0.28 * (1.0 - iKick));
    float ripple = exp(-pow((r - rippleR) / 0.018, 2.0)) * iKick * 0.55;

    float stroke = (bristle * wet * edgeMask * drawn * (0.45 + 0.55 * iEnergy) + tip * edgeMask * 0.85) * life;
    float halo = exp(-abs(r - centreLine) * 14.0) * drawn * life * (0.12 + 0.18 * iBass);

    float3 col = mix(mix(c2, c1, clamp(along, 0.0, 1.0)), c3, clamp(tIdx / threads, 0.0, 1.0));
    float alpha = clamp((stroke * 0.42 + halo * 0.35 + ripple * 0.30) * (0.65 + 0.35 * iMid + 0.25 * iTreble), 0.0, 0.52);
    return half4(half3(col) * half(alpha), half(alpha));
}
"""

/**
 * Minimal: Eclipse (adapted from Lucent's Eclipse.hlsl, MIT).
 * A dark solar eclipse disc ringed by a silky coronal halo whose streamers
 * stir with the music and flare with diamond beads along the edge on beats.
 */
private const val ECLIPSE_SKSL = """
uniform float2 iResolution;
uniform float iWindowWidth;
uniform float iOffsetX;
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
    float2 p = (fragCoord - iResolution * 0.5) / (minSide * 0.5);

    float r = length(p);
    float ang = atan(p.y, p.x);
    float moonR = 0.42 + iBass * 0.025;
    float height = max(r - moonR, 0.0);

    float drift = iTime * 0.22;
    float streamers = fbm(float2(ang * 3.0 + 0.25 * sin(drift * 2.5), height * 1.4 - drift)) * 0.65
                    + noise(float2(ang * 9.0, height * 2.2 - drift * 1.8)) * 0.35;

    float outside = smoothstep(moonR - 0.012, moonR + 0.015, r);
    float corona = exp(-height * (4.2 - iBass * 1.4)) * (0.45 + 0.85 * streamers) * outside;
    float rim = exp(-pow((r - moonR) / (0.014 + iKick * 0.010), 2.0));

    // Diamond-ring beads flaring along the upper-right rim on beats.
    float beadAng = ang + 0.75 + 0.15 * sin(iTime * 0.4);
    float bead = exp(-pow(sin(beadAng * 0.5), 2.0) * 32.0) * exp(-pow((r - moonR) / 0.032, 2.0)) * (0.35 + iKick * 1.2);

    float3 col = mix(c1, c2, clamp(height * 1.8, 0.0, 1.0));
    col = mix(col, float3(1.0, 0.98, 0.94), clamp(rim * 0.65 + bead * 0.85, 0.0, 1.0));

    float alpha = clamp((corona * (0.28 + 0.24 * iEnergy) + rim * (0.28 + 0.22 * iMid) + bead * 0.32), 0.0, 0.48);
    return half4(half3(col) * half(alpha), half(alpha));
}
"""

/**
 * Cyberpunk: Hex Grid (inspired by Lucent's HexFault & NeonLattice, MIT).
 * Analytical 2D hexagonal lattice whose edges and cells pulse subtly across
 * the frequency spectrum with beat-synced chromatic rings.
 */
private const val HEX_GRID_SKSL = """
uniform float2 iResolution;
uniform float iWindowWidth;
uniform float iOffsetX;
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
    float2 globalPos = float2(fragCoord.x + iOffsetX, fragCoord.y);
    float scale = 56.0;
    float2 uv = (globalPos - float2(iWindowWidth * 0.5, iResolution.y * 0.5)) / scale;
    uv.y += iTime * 0.12;

    float4 hc = hexCoords(uv);
    float d = 0.5 - hexDist(hc.xy);
    float edge = smoothstep(0.065, 0.0, d);

    float cellSeed = hash(floor(hc.zw * 2.0));
    float distFromCenter = length(hc.zw) * 0.14;
    float wave = sin(distFromCenter * 6.0 - iTime * 2.4) * 0.5 + 0.5;
    float cellPulse = smoothstep(0.45, 1.0, wave * (0.4 + 0.6 * cellSeed)) * (0.35 + 0.65 * iBass + 0.5 * iKick);

    // Subtle cyberpunk horizontal scanline modulation.
    float scan = 0.88 + 0.12 * sin(fragCoord.y * 1.6);

    float3 col = mix(c1, c2, clamp(cellSeed, 0.0, 1.0));
    col = mix(col, c3, clamp(iKick * 0.6 + iTreble * 0.35, 0.0, 1.0));

    float fillGlow = smoothstep(0.0, 0.35, d) * cellPulse * 0.14;
    float lineGlow = edge * (0.14 + 0.24 * cellPulse + 0.16 * iMid);
    float alpha = clamp((lineGlow + fillGlow) * scan * (0.65 + 0.35 * iEnergy), 0.0, 0.38);
    return half4(half3(col) * half(alpha), half(alpha));
}
"""

/**
 * Cyberpunk: Neon Horizon (inspired by Lucent's NeonSquare & retro synthwave grids, MIT).
 * A perspective neon grid scrolling forward with the music beneath a soft
 * pulsing synthwave horizon glow.
 */
private const val NEON_HORIZON_SKSL = """
uniform float2 iResolution;
uniform float iWindowWidth;
uniform float iOffsetX;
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
    float nx = (fragCoord.x + iOffsetX) / max(iWindowWidth, 1.0) * 2.0 - 1.0;
    float ny = 1.0 - fragCoord.y / max(iResolution.y, 1.0); // 0 bottom, 1 top
    float horizon = 0.48;

    float horizonDist = abs(ny - horizon);
    float horizonGlow = exp(-horizonDist * (9.5 - iBass * 3.0)) * (0.28 + 0.25 * iBass + 0.25 * iKick);

    // Soft synthwave sun glow above the horizon.
    float2 sunPos = float2(nx * (iWindowWidth / max(iResolution.y, 1.0)), ny - (horizon + 0.14));
    float sunR = length(sunPos);
    float sunDisc = smoothstep(0.24 + iBass * 0.025, 0.21, sunR) * step(horizon, ny);
    float sunBands = 0.72 + 0.28 * smoothstep(-0.2, 0.2, sin((ny - horizon) * 85.0 - iTime * 1.2));
    float sun = sunDisc * sunBands * 0.22;

    // Perspective floor grid below the horizon.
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

    float alpha = clamp((horizonGlow + sun + grid) * (0.70 + 0.30 * iEnergy), 0.0, 0.42);
    return half4(half3(col) * half(alpha), half(alpha));
}
"""
