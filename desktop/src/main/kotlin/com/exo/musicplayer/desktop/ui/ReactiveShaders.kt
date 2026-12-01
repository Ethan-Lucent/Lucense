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
 * feedback FBOs), seamless across 360°, dithered to eliminate dark-theme
 * gradient banding, and driven by monotonic [iTravel] + beat [iRingAge] so
 * scrolling never glitches backwards and beat ripples expand cleanly outward.
 */
internal class ReactiveSkslShader private constructor(
    effect: RuntimeEffect,
    private val minimalPalette: Boolean
) {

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
        color: Color,
        travel: Float = time * 0.06f,
        ringAge: Float = -1f,
        intensity: Float = 1f
    ): ShaderBrush {
        val gain = intensity.coerceIn(0.45f, 1.6f)
        val drive = 0.5f + 0.5f * gain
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
        builder.uniform("iResolution", width.coerceAtLeast(1f), height.coerceAtLeast(1f))
        builder.uniform("iWindowWidth", windowWidth.coerceAtLeast(1f))
        builder.uniform("iOffsetX", offsetX)
        builder.uniform("iTime", time)
        builder.uniform("iTravel", travel.coerceAtLeast(0f))
        builder.uniform("iRingAge", ringAge)
        builder.uniform("iIntensity", gain)
        builder.uniform("iBass", (bass * drive).coerceIn(0f, 1.5f))
        builder.uniform("iMid", (mid * drive).coerceIn(0f, 1.5f))
        builder.uniform("iTreble", (treble * drive).coerceIn(0f, 1.5f))
        builder.uniform("iKick", (kick * drive).coerceIn(0f, 1.5f))
        builder.uniform("iEnergy", (energy * drive).coerceIn(0f, 1.5f))
        builder.uniform("c1", color.red, color.green, color.blue)
        builder.uniform("c2", secondary.red, secondary.green, secondary.blue)
        builder.uniform("c3", tertiary.red, tertiary.green, tertiary.blue)
        return ShaderBrush(builder.makeShader())
    }

    companion object {
        val enso: ReactiveSkslShader? by lazy { compile(ENSO_SKSL, minimalPalette = true) }
        val eclipse: ReactiveSkslShader? by lazy { compile(ECLIPSE_SKSL, minimalPalette = true) }
        val hexGrid: ReactiveSkslShader? by lazy { compile(HEX_GRID_SKSL, minimalPalette = false) }
        val neonHorizon: ReactiveSkslShader? by lazy { compile(NEON_HORIZON_SKSL, minimalPalette = false) }

        private fun compile(source: String, minimalPalette: Boolean): ReactiveSkslShader? =
            runCatching { ReactiveSkslShader(RuntimeEffect.makeForShader(source), minimalPalette) }.getOrNull()
    }
}

internal fun DrawScope.reactiveSksl(
    shader: ReactiveSkslShader?,
    t: Float,
    color: Color,
    pulse: Pulse,
    place: Placement,
    intensity: Float = 1f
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
        color = color,
        travel = pulse.travel,
        ringAge = pulse.latestRingAge(t),
        intensity = intensity
    )
    drawRect(brush)
}

/**
 * Minimal: Enso (adapted from Lucent's Enso.hlsl, MIT).
 * A luminous zen ink brush circle swept smoothly across the backdrop with fine
 * feathered bristle threads, subtle ink halo, and true outward-expanding beat ripples.
 */
private const val ENSO_SKSL = """
uniform float2 iResolution;
uniform float iWindowWidth;
uniform float iOffsetX;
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
    float2 p = (fragCoord - iResolution * 0.5) / (minSide * 0.5);

    float cycle = 10.5;
    float idx = floor(iTime / cycle);
    float ct = iTime - idx * cycle;
    float drawFrac = clamp(ct / 2.4, 0.0, 1.0);
    float head = drawFrac * drawFrac * (3.0 - 2.0 * drawFrac) * 0.70 + drawFrac * 0.30;
    float life = smoothstep(0.0, 0.25, ct) * (1.0 - smoothstep(7.8, 10.2, ct));

    float seedA = hash(float2(idx, 1.7));
    float seedB = hash(float2(idx, 5.3));
    float radius = 0.55 + 0.07 * seedB + iBass * 0.042 + iKick * 0.015;
    float startAngle = seedA * 6.2831853 + iTime * 0.03;
    float sweep = 6.2831853 * (0.84 + 0.10 * seedB);

    float r = length(p);
    float ang = atan(p.y, p.x);
    float along = mod(startAngle - ang + 12.56637, 6.2831853) / sweep;
    float wobble = 1.0 + 0.022 * sin(along * 5.0 + seedA * 6.0) - 0.038 * along;
    float centreLine = radius * wobble;

    float pressure = 0.74 + iBass * 0.52 + iKick * 0.18;
    float taper = (0.72 + 0.28 * smoothstep(0.0, 0.08, along)) * (1.0 - 0.58 * smoothstep(0.62, 1.0, along));
    float halfWidth = 0.070 * pressure * taper;
    float across = (r - centreLine) / max(halfWidth, 0.001);

    float threads = 11.0;
    float lane = (across * 0.5 + 0.5) * threads + (noise(float2(along * 3.2, idx * 4.0)) - 0.5) * 0.55;
    float tIdx = floor(lane);
    float f = fract(lane);
    float bristle = exp(-sq((f - 0.5) / 0.20));
    float dryness = smoothstep(0.24, 1.0, along) * 0.54;
    float wet = smoothstep(dryness - 0.06, dryness + 0.24, noise(float2(tIdx * 3.1 + idx * 9.0, along * 5.8)) + 0.38);
    float edgeMask = 1.0 - smoothstep(0.78, 1.04, abs(across));

    // Smooth feathered brush tips (zero pixelated cutoff).
    float drawn = smoothstep(0.0, 0.035, along) * (1.0 - smoothstep(head - 0.025, head + 0.015, along))
                * (1.0 - smoothstep(0.96, 1.02, along));
    float tip = exp(-sq((along - head) / 0.022)) * (1.0 - smoothstep(2.2, 2.6, ct)) * smoothstep(0.0, 0.15, ct);

    // True outward-expanding echo ripple on beats (circular around base radius, zero seam).
    float ripple = 0.0;
    if (iRingAge >= 0.0 && iRingAge < 1.2) {
        float rp = iRingAge / 1.2;
        float rippleR = radius + 0.04 + rp * 0.44;
        float rippleFade = (1.0 - rp) * (1.0 - rp);
        ripple = exp(-sq((r - rippleR) / (0.014 + rp * 0.018))) * rippleFade * 0.65;
    }

    float stroke = (bristle * wet * edgeMask * drawn * (0.52 + 0.48 * iEnergy) + tip * edgeMask * 0.75) * life;
    float halo = exp(-abs(r - centreLine) * 12.0) * drawn * life * (0.14 + 0.20 * iBass);
    float ambientRing = exp(-abs(r - radius) * 26.0) * 0.07 * (0.6 + 0.4 * sin(iTime * 0.8));

    float3 col = mix(mix(c1, c2, clamp(along * 0.85, 0.0, 1.0)), c3, clamp(tIdx / threads * 0.55, 0.0, 1.0));
    col = mix(col, c2, clamp(tip * 0.7 + ripple * 0.6, 0.0, 1.0));

    float alpha = clamp((stroke * 0.44 + halo * 0.34 + ripple * 0.36 + ambientRing) * (0.68 + 0.32 * iMid + 0.20 * iTreble) * iIntensity, 0.0, 0.64);
    float dither = (hash(fragCoord + fract(iTime * 11.0)) - 0.5) / 255.0;
    alpha = clamp(alpha + dither, 0.0, 0.66);
    return half4(half3(col) * half(alpha), half(alpha));
}
"""

/**
 * Minimal: Eclipse (adapted from Lucent's Eclipse.hlsl, MIT).
 * A dark solar eclipse disc ringed by seamless 360-degree coronal streamers
 * (sampled in periodic polar space with zero angle seam), twin diamond-ring
 * beads that flare on beats, and expanding coronal shockwaves.
 */
private const val ECLIPSE_SKSL = """
uniform float2 iResolution;
uniform float iWindowWidth;
uniform float iOffsetX;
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
    float2 p = (fragCoord - iResolution * 0.5) / (minSide * 0.5);

    float r = length(p);
    float ang = atan(p.y, p.x);
    // Unit direction vector on the circle: 100% periodic across -pi/+pi (zero horizontal seam).
    float2 dir = p / max(r, 0.0001);

    float moonR = 0.41 + iBass * 0.028 + iKick * 0.012;
    float height = max(r - moonR, 0.0);

    float drift = iTime * 0.18 + iTravel * 1.4;
    float rot = drift * 0.25;
    float cr = cos(rot);
    float sr = sin(rot);
    float2 rdir = float2(dir.x * cr - dir.y * sr, dir.x * sr + dir.y * cr);

    float streamers = fbm(rdir * (2.6 + height * 1.2) - float2(drift * 0.35, -drift * 0.22)) * 0.62
                    + noise(rdir * (6.8 - height * 0.8) + float2(-drift * 0.55, drift * 0.42)) * 0.38;
    // Soft organic radial wisps radiating outward from the solar limb.
    float rays = 0.72 + 0.28 * sin(ang * 9.0 + drift * 0.7) * sin(ang * 4.0 - drift * 0.45);

    float outside = smoothstep(moonR - 0.010, moonR + 0.014, r);
    float corona = exp(-height * (3.9 - iBass * 1.35)) * (0.42 + 0.82 * streamers) * rays * outside;
    float rim = exp(-sq((r - moonR) / (0.012 + iKick * 0.010)));

    // Expanding coronal shockwave ring on kicks.
    float shock = 0.0;
    if (iRingAge >= 0.0 && iRingAge < 1.2) {
        float sp = iRingAge / 1.2;
        float shockR = moonR + 0.02 + sp * 0.52;
        float shockFade = (1.0 - sp) * (1.0 - sp);
        shock = exp(-sq((r - shockR) / (0.018 + sp * 0.024))) * shockFade * 0.42 * outside;
    }

    // Primary and secondary diamond-ring beads along the eclipse rim.
    float beadAng1 = ang + 0.72 + 0.14 * sin(iTime * 0.35);
    float bead1 = exp(-sq(sin(beadAng1 * 0.5)) * 38.0) * exp(-sq((r - moonR) / 0.034)) * (0.42 + iKick * 1.25);
    float beadAng2 = ang - 2.35 - 0.10 * cos(iTime * 0.28);
    float bead2 = exp(-sq(sin(beadAng2 * 0.5)) * 52.0) * exp(-sq((r - moonR) / 0.024)) * (0.18 + iTreble * 0.55);

    // Subtle dark lunar occluder disc with faint earthshine near the rim.
    float insideDisc = 1.0 - smoothstep(moonR - 0.014, moonR + 0.004, r);
    float earthshine = insideDisc * exp(-max(moonR - r, 0.0) * 14.0) * 0.08 * (0.6 + 0.4 * iEnergy);

    float3 col = mix(c1, c2, clamp(height * 1.65, 0.0, 1.0));
    col = mix(col, c3, clamp(height * 0.9 - 0.15, 0.0, 0.45));
    col = mix(col, float3(1.0, 0.98, 0.94), clamp(rim * 0.65 + (bead1 + bead2) * 0.85 + shock * 0.45, 0.0, 1.0));

    float lightAlpha = corona * (0.28 + 0.24 * iEnergy) + rim * (0.30 + 0.22 * iMid) + (bead1 + bead2) * 0.34 + shock * 0.32 + earthshine;
    float alpha = clamp(lightAlpha * iIntensity, 0.0, 0.64);
    float dither = (hash(fragCoord + fract(iTime * 9.0)) - 0.5) / 255.0;
    alpha = clamp(alpha + dither, 0.0, 0.66);
    return half4(half3(col) * half(alpha), half(alpha));
}
"""

/**
 * Cyberpunk: Hex Grid (inspired by Lucent's HexFault & NeonLattice, MIT).
 * Analytical 2D hexagonal lattice with flicker-free integer cell IDs, monotonic
 * scroll, double-bevel neon traces, and expanding beat shockwave rings.
 */
private const val HEX_GRID_SKSL = """
uniform float2 iResolution;
uniform float iWindowWidth;
uniform float iOffsetX;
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
    float2 globalPos = float2(fragCoord.x + iOffsetX, fragCoord.y);
    float scale = 58.0;
    float2 centered = globalPos - float2(iWindowWidth * 0.5, iResolution.y * 0.5);
    float2 uv = centered / scale;
    // Monotonic scroll: glides smoothly and accelerates with music energy without ever jumping backwards.
    uv.y += iTime * 0.11 + iTravel * 1.8;

    float4 hc = hexCoords(uv);
    float d = 0.5 - hexDist(hc.xy);
    // Crisp inner trace + soft outer edge bloom.
    float fineEdge = smoothstep(0.036, 0.0, d);
    float softEdge = smoothstep(0.11, 0.0, d);

    // Round to nearest integer lattice key so cell boundaries never flicker diagonally.
    float2 cellKey = floor(hc.zw * 2.0 + 0.5);
    float cellSeed = hash(cellKey);
    float screenDist = length(centered) / max(min(iWindowWidth, iResolution.y) * 0.5, 1.0);
    float wave = sin(screenDist * 5.5 - iTime * 2.1 - iTravel * 6.0) * 0.5 + 0.5;
    float cellPulse = smoothstep(0.40, 1.0, wave * (0.45 + 0.55 * cellSeed)) * (0.32 + 0.62 * iBass + 0.45 * iKick);

    // Outward-expanding beat shockwave ring across the hex lattice.
    float ringWave = 0.0;
    if (iRingAge >= 0.0 && iRingAge < 1.2) {
        float rp = iRingAge / 1.2;
        float ringRadius = rp * 1.45;
        float ringFade = (1.0 - rp) * (1.0 - rp);
        float dr = (screenDist - ringRadius) / 0.14;
        ringWave = exp(-(dr * dr)) * ringFade;
    }

    // Subtle cyberpunk scanline + gentle edge vignette so text stays crisp.
    float scan = 0.90 + 0.10 * sin(fragCoord.y * 1.5);
    float vignette = 1.0 - smoothstep(0.75, 1.65, screenDist) * 0.35;

    float3 col = mix(c1, c2, clamp(cellSeed, 0.0, 1.0));
    col = mix(col, c3, clamp(ringWave * 0.85 + iKick * 0.45 + iTreble * 0.30, 0.0, 1.0));

    float fillGlow = smoothstep(0.0, 0.32, d) * (cellPulse * 0.13 + ringWave * 0.18);
    float lineGlow = fineEdge * (0.16 + 0.24 * cellPulse + 0.28 * ringWave + 0.14 * iMid)
                   + softEdge * (0.06 + 0.12 * ringWave + 0.08 * iBass);
    float alpha = clamp((lineGlow + fillGlow) * scan * vignette * (0.68 + 0.32 * iEnergy) * iIntensity, 0.0, 0.56);
    float dither = (hash(fragCoord + fract(iTime * 13.0)) - 0.5) / 255.0;
    alpha = clamp(alpha + dither, 0.0, 0.58);
    return half4(half3(col) * half(alpha), half(alpha));
}
"""

/**
 * Cyberpunk: Neon Horizon (inspired by Lucent's NeonSquare & outrun grids, MIT).
 * Monotonic perspective neon grid (zero backwards-jump glitches), anti-aliased
 * horizon haze, sliced retro sun, glowing synthwave mountain ridge, and beat pulses.
 */
private const val NEON_HORIZON_SKSL = """
uniform float2 iResolution;
uniform float iWindowWidth;
uniform float iOffsetX;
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
    float w = max(iWindowWidth, 1.0);
    float h = max(iResolution.y, 1.0);
    float nx = (fragCoord.x + iOffsetX) / w * 2.0 - 1.0;
    float ny = 1.0 - fragCoord.y / h; // 0 bottom, 1 top
    float horizon = 0.47;

    float horizonDist = abs(ny - horizon);
    float horizonGlow = exp(-horizonDist * (10.5 - iBass * 3.2)) * (0.28 + 0.24 * iBass + 0.26 * iKick);

    // Perfectly round sliced retro synthwave sun above the horizon (nx spans 2.0, ny spans 1.0).
    float aspect = w / h;
    float2 sunPos = float2(nx * 0.5 * aspect, ny - (horizon + 0.16));
    float sunR = length(sunPos);
    float sunRadius = 0.22 + iBass * 0.020 + iKick * 0.008;
    float sunDisc = smoothstep(sunRadius + 0.008, sunRadius - 0.008, sunR) * smoothstep(horizon - 0.004, horizon + 0.008, ny);
    float sunVisY = clamp((ny - horizon) / max(0.16 + sunRadius, 0.01), 0.0, 1.0);
    // Solid upper hemisphere, 4-5 iconic horizontal sunset slices widening cleanly toward the horizon.
    float sliceWave = sin((ny - horizon) * 165.0 - iTime * 0.85);
    float sliceCutoff = mix(0.42, -1.12, smoothstep(0.02, 0.56, sunVisY));
    float sunSlices = smoothstep(sliceCutoff - 0.16, sliceCutoff + 0.16, sliceWave);
    float sunHalo = exp(-max(sunR - sunRadius, 0.0) * 8.0) * smoothstep(horizon - 0.04, horizon + 0.06, ny) * (0.14 + 0.12 * iBass);
    float sun = sunDisc * mix(0.08, 1.0, sunSlices) * 0.36 + sunHalo;

    // Subtle synthwave mountain silhouette along the horizon with a glowing ridge line.
    float ridge = (abs(sin(nx * 2.6 + 0.4)) * 0.055 + abs(sin(nx * 6.3 - 1.1)) * 0.024 + abs(cos(nx * 11.5)) * 0.010)
                * smoothstep(0.18, 0.62, abs(nx));
    float ridgeY = horizon + ridge;
    float ridgeGlow = exp(-abs(ny - ridgeY) * 110.0) * step(horizon - 0.002, ny) * (0.18 + 0.22 * iMid);
    float inMountain = step(horizon, ny) * (1.0 - smoothstep(ridgeY - 0.004, ridgeY + 0.004, ny));
    sun *= (1.0 - inMountain * 0.82);

    // Analytically anti-aliased perspective floor grid below the horizon using monotonic iTravel.
    float grid = 0.0;
    float floorWave = 0.0;
    if (ny < horizon) {
        float below = max(horizon - ny, 0.014);
        float depth = 1.0 / below;
        float gx = nx * depth * 0.82;
        float gz = depth * 0.46 + iTime * 0.95 + iTravel * 14.0;

        float lineX = abs(fract(gx + 0.5) - 0.5);
        float lineZ = abs(fract(gz + 0.5) - 0.5);
        // Analytical screen-space footprints eliminate far-corner Nyquist moire at every resolution.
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

    float alpha = clamp((horizonGlow + sun + ridgeGlow + grid + floorWave) * (0.72 + 0.28 * iEnergy) * iIntensity, 0.0, 0.58);
    float dither = (hash(fragCoord + fract(iTime * 7.0)) - 0.5) / 255.0;
    alpha = clamp(alpha + dither, 0.0, 0.60);
    return half4(half3(col) * half(alpha), half(alpha));
}
"""
