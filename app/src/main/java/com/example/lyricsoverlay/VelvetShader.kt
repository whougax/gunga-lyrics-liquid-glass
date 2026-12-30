package com.example.lyricsoverlay

import android.os.SystemClock
import kotlin.math.PI

// Shared time base so the GL velvet background and the AGSL glass views
// sample the same moment of the loop. Every term in the shaders uses integer
// multiples of the phase, so wrapping 2*PI is mathematically seamless.
object VelvetClock {
    const val PERIOD_SECONDS = 72f
    private val epoch = SystemClock.elapsedRealtimeNanos()

    fun phase(): Float {
        val sec = (SystemClock.elapsedRealtimeNanos() - epoch) / 1_000_000_000f
        val u = (sec % PERIOD_SECONDS) / PERIOD_SECONDS
        return u * 2f * PI.toFloat()
    }
}

object VelvetShader {
    const val VERT = """
attribute vec2 aPos;
varying vec2 vUv;
void main() {
    vUv = aPos * 0.5 + 0.5;
    gl_Position = vec4(aPos, 0.0, 1.0);
}
"""

    // GPU procedural velvet. uQuality 1.0 = full detail, 0.0 = lite.
    const val FRAG = """
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
uniform vec2 uRes;
uniform float uPhase;
uniform vec3 uColA;
uniform vec3 uColB;
uniform float uQuality;
varying vec2 vUv;

float hash21(vec2 p) {
    p = fract(p * vec2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}

vec2 flow(vec2 p, float ph, float q) {
    vec2 w = p;
    w += 0.24 * vec2(sin(p.y * 2.3 + ph), cos(p.x * 2.1 - ph));
    w += 0.11 * vec2(sin(p.y * 4.7 - 2.0 * ph + 1.3), cos(p.x * 5.1 + 2.0 * ph + 0.7));
    if (q > 0.5) {
        w += 0.055 * vec2(sin(p.y * 9.3 + 3.0 * ph), cos(p.x * 10.1 - 3.0 * ph));
        w += 0.030 * vec2(sin(p.y * 15.5 - 4.0 * ph), cos(p.x * 14.7 + 4.0 * ph));
    }
    return w;
}

float height(vec2 q, float ph, float qy) {
    float h = sin(q.x * 3.1 + sin(q.y * 2.7 + ph) * 1.6 + ph);
    h += 0.62 * sin(q.y * 4.3 - sin(q.x * 3.3 - ph) * 1.4 - 2.0 * ph);
    h += 0.34 * sin((q.x + q.y) * 6.1 + 3.0 * ph);
    if (qy > 0.5) {
        h += 0.18 * sin((q.x - q.y * 0.8) * 9.7 + sin(q.y * 6.0 + 2.0 * ph) + 4.0 * ph);
    }
    return h;
}

void main() {
    float aspect = uRes.x / max(uRes.y, 1.0);
    vec2 p = (vUv - 0.5) * vec2(aspect, 1.0);
    float ph = uPhase;
    float qy = uQuality;
    vec2 q = flow(p, ph, qy);
    float e = 0.014;
    float h0 = height(q, ph, qy);
    float hx = height(q + vec2(e, 0.0), ph, qy);
    float hy = height(q + vec2(0.0, e), ph, qy);
    vec3 n = normalize(vec3((h0 - hx) * 7.0, (h0 - hy) * 7.0, 1.0));
    vec3 L = normalize(vec3(-0.45, 0.62, 0.64));
    float diff = clamp(dot(n, L) * 0.5 + 0.5, 0.0, 1.0);
    float spec = pow(clamp(dot(n, normalize(L + vec3(0.0, 0.0, 1.0))), 0.0, 1.0), 28.0);
    float blend = clamp(0.5 + 0.42 * sin(q.x * 1.3 - q.y * 1.7 + ph) + 0.22 * h0, 0.0, 1.0);
    vec3 base = mix(uColA, uColB, smoothstep(0.08, 0.92, blend));
    float body = mix(0.28, 1.12, smoothstep(-1.35, 1.25, h0));
    vec3 col = base * body * (0.42 + 0.72 * diff);
    float ridge = 1.0 - abs(sin(q.x * 5.3 + sin(q.y * 4.1 + 2.0 * ph) * 1.2 + 2.0 * ph));
    ridge = pow(clamp(ridge, 0.0, 1.0), 7.0);
    float ridge2 = 1.0 - abs(sin(q.y * 6.1 - q.x * 2.3 - 3.0 * ph));
    ridge2 = pow(clamp(ridge2, 0.0, 1.0), 9.0);
    vec3 caus = mix(base, vec3(1.0), 0.42);
    col += caus * (ridge * 0.55 + ridge2 * 0.28) * (0.35 + 0.65 * diff);
    col += vec3(1.0, 0.97, 0.95) * spec * 0.16;
    col *= mix(0.55, 1.0, smoothstep(-1.6, -0.2, h0));
    vec2 cc = (vUv - vec2(0.5, 0.48)) * vec2(aspect * 0.78, 1.0);
    float d = length(cc);
    float centre = smoothstep(0.06, 0.72, d);
    col *= mix(0.36, 1.0, centre);
    float lum = dot(col, vec3(0.299, 0.587, 0.114));
    col = mix(vec3(lum) * 0.55 + vec3(0.012, 0.012, 0.02), col, mix(0.45, 1.0, centre));
    float g = hash21(gl_FragCoord.xy + vec2(ph * 9.0, ph * 5.0)) - 0.5;
    col += g * 0.024;
    vec2 sc = vUv * vec2(max(aspect, 1.0), 1.0) * 38.0;
    vec2 cell = floor(sc);
    vec2 cf = fract(sc) - 0.5;
    float rnd = hash21(cell + 3.7);
    float present = step(0.982, rnd);
    float rate = 1.0 + floor(rnd * 5.0);
    float tw = 0.5 + 0.5 * sin(ph * rate + rnd * 62.83);
    tw = pow(tw, 14.0);
    float sp = present * tw * smoothstep(0.11, 0.0, length(cf));
    col += vec3(1.0, 1.0, 1.0) * sp * 0.9 * mix(0.35, 1.0, centre);
    gl_FragColor = vec4(clamp(col, 0.0, 1.0), 1.0);
}
"""
}

// AGSL (SkSL) sources for the Android 13+ RuntimeShader glass path.
object GlassShaderSource {
    // Shared liquid velvet function, matching the GLSL background so glass on
    // the full path refracts the real animated backdrop under it.
    private const val VELVET_FUNCS = """
const float PI = 3.14159265;
float vhash(vec2 p) {
    p = fract(p * vec2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}
vec2 vflow(vec2 p, float ph) {
    vec2 w = p;
    w += 0.24 * vec2(sin(p.y * 2.3 + ph), cos(p.x * 2.1 - ph));
    w += 0.11 * vec2(sin(p.y * 4.7 - 2.0 * ph + 1.3), cos(p.x * 5.1 + 2.0 * ph + 0.7));
    w += 0.055 * vec2(sin(p.y * 9.3 + 3.0 * ph), cos(p.x * 10.1 - 3.0 * ph));
    return w;
}
float vheight(vec2 q, float ph) {
    float h = sin(q.x * 3.1 + sin(q.y * 2.7 + ph) * 1.6 + ph);
    h += 0.62 * sin(q.y * 4.3 - sin(q.x * 3.3 - ph) * 1.4 - 2.0 * ph);
    h += 0.34 * sin((q.x + q.y) * 6.1 + 3.0 * ph);
    h += 0.18 * sin((q.x - q.y * 0.8) * 9.7 + sin(q.y * 6.0 + 2.0 * ph) + 4.0 * ph);
    return h;
}
vec3 velvetColor(vec2 uv, vec2 res, float ph, vec3 colA, vec3 colB) {
    float aspect = res.x / max(res.y, 1.0);
    vec2 p = (uv - 0.5) * vec2(aspect, 1.0);
    vec2 q = vflow(p, ph);
    float e = 0.014;
    float h0 = vheight(q, ph);
    float hx = vheight(q + vec2(e, 0.0), ph);
    float hy = vheight(q + vec2(0.0, e), ph);
    vec3 n = normalize(vec3((h0 - hx) * 7.0, (h0 - hy) * 7.0, 1.0));
    vec3 L = normalize(vec3(-0.45, 0.62, 0.64));
    float diff = clamp(dot(n, L) * 0.5 + 0.5, 0.0, 1.0);
    float spec = pow(clamp(dot(n, normalize(L + vec3(0.0, 0.0, 1.0))), 0.0, 1.0), 28.0);
    float blend = clamp(0.5 + 0.42 * sin(q.x * 1.3 - q.y * 1.7 + ph) + 0.22 * h0, 0.0, 1.0);
    vec3 base = mix(colA, colB, smoothstep(0.08, 0.92, blend));
    float body = mix(0.28, 1.12, smoothstep(-1.35, 1.25, h0));
    vec3 col = base * body * (0.42 + 0.72 * diff);
    float ridge = 1.0 - abs(sin(q.x * 5.3 + sin(q.y * 4.1 + 2.0 * ph) * 1.2 + 2.0 * ph));
    ridge = pow(clamp(ridge, 0.0, 1.0), 7.0);
    float ridge2 = 1.0 - abs(sin(q.y * 6.1 - q.x * 2.3 - 3.0 * ph));
    ridge2 = pow(clamp(ridge2, 0.0, 1.0), 9.0);
    vec3 caus = mix(base, vec3(1.0, 1.0, 1.0), 0.42);
    col += caus * (ridge * 0.55 + ridge2 * 0.28) * (0.35 + 0.65 * diff);
    col += vec3(1.0, 0.97, 0.95) * spec * 0.16;
    col *= mix(0.55, 1.0, smoothstep(-1.6, -0.2, h0));
    vec2 cc = (uv - vec2(0.5, 0.48)) * vec2(aspect * 0.78, 1.0);
    float d = length(cc);
    float centre = smoothstep(0.06, 0.72, d);
    col *= mix(0.36, 1.0, centre);
    float vlum = dot(col, vec3(0.299, 0.587, 0.114));
    col = mix(vec3(vlum) * 0.55 + vec3(0.012, 0.012, 0.02), col, mix(0.45, 1.0, centre));
    float vg = vhash(uv * res + vec2(ph * 9.0, ph * 5.0)) - 0.5;
    col += vg * 0.024;
    vec2 vsc = uv * vec2(max(aspect, 1.0), 1.0) * 38.0;
    vec2 vcell = floor(vsc);
    vec2 vcf = fract(vsc) - 0.5;
    float vrnd = vhash(vcell + 3.7);
    float vpresent = step(0.982, vrnd);
    float vrate = 1.0 + floor(vrnd * 5.0);
    float vtw = 0.5 + 0.5 * sin(ph * vrate + vrnd * 62.83);
    vtw = pow(vtw, 14.0);
    float vsp = vpresent * vtw * smoothstep(0.11, 0.0, length(vcf));
    col += vec3(1.0, 1.0, 1.0) * vsp * 0.9 * mix(0.35, 1.0, centre);
    return col;
}
"""

    val GLASS: String = """
uniform float2 uSize;
uniform float2 uOffset;
uniform float2 uScreen;
uniform float uRadius;
uniform float uPhase;
uniform float3 uColA;
uniform float3 uColB;
uniform float uDark;
uniform float uPress;
uniform float uQuality;
$VELVET_FUNCS

float sdRound(vec2 p, vec2 halfSize, float r) {
    vec2 q = abs(p) - halfSize + vec2(r, r);
    return length(max(q, vec2(0.0, 0.0))) + min(max(q.x, q.y), 0.0) - r;
}

// Transparent glass: always sample the real animated velvet behind it at
// screen position, so the glass bends and blurs the live background.
vec3 sampleAt(vec2 local) {
    vec2 s = local + uOffset;
    vec2 uv = s / max(uScreen, vec2(1.0, 1.0));
    uv.y = 1.0 - uv.y;
    return velvetColor(uv, uScreen, uPhase, uColA, uColB);
}

half4 main(float2 coord) {
    vec2 center = uSize * 0.5;
    float dist = sdRound(coord - center, uSize * 0.5, uRadius);
    if (dist > 0.75) {
        return half4(0.0, 0.0, 0.0, 0.0);
    }
    float inside = max(-dist, 0.0);
    vec2 n = normalize(coord - center + vec2(0.0001, 0.0001));
    float edgeW = max(min(uSize.x, uSize.y) * 0.34, 16.0);
    float t = clamp(inside / edgeW, 0.0, 1.0);
    float bev = 1.0 - sqrt(max(1.0 - (1.0 - t) * (1.0 - t), 0.0));
    // Stronger refraction at the rim, clear in the middle: the backdrop bends
    // like real glass instead of looking flat.
    float bendAmt = bev * edgeW * 0.85;
    vec2 distorted = coord - n * bendAmt;
    vec3 col;
    if (uQuality < 0.75) {
        col = sampleAt(distorted);
    } else {
        vec2 o = vec2(2.6 + 3.0 * (1.0 - uQuality));
        vec3 c0 = sampleAt(distorted) * 2.0;
        vec3 c1 = sampleAt(distorted + vec2(o.x, o.y));
        vec3 c2 = sampleAt(distorted + vec2(-o.x, o.y));
        vec3 c3 = sampleAt(distorted + vec2(o.x, -o.y));
        vec3 c4 = sampleAt(distorted + vec2(-o.x, -o.y));
        col = (c0 + c1 + c2 + c3 + c4) / 6.0;
        if (bev > 0.025) {
            float disp = bev * 3.0;
            vec3 cr = sampleAt(coord - n * (bendAmt + disp));
            vec3 cb = sampleAt(coord - n * (bendAmt - disp));
            col.r = mix(col.r, cr.r, 0.65);
            col.b = mix(col.b, cb.b, 0.65);
        }
    }
    float lum = dot(col, vec3(0.299, 0.587, 0.114));
    // Keep the backdrop colours: no wash-out towards grey, only a small boost.
    col = max(mix(vec3(lum, lum, lum), col, 1.12), vec3(0.0, 0.0, 0.0));
    // Clear glass: no fill. Only a very thin tint keeps contrast in light mode.
    float clearAmt = mix(0.025, 0.012, uDark);
    vec3 tintCol = mix(vec3(0.97, 0.97, 0.97), vec3(0.075, 0.075, 0.075), uDark);
    col = mix(col, tintCol, clearAmt);
    float facing = clamp(0.5 + 0.5 * (-n.x * 0.55 - n.y * 0.75), 0.0, 1.0);
    // Thin bright rim on the lit side, soft dark inner edge on the opposite side.
    float edgeBand = exp(-inside / 3.2);
    col += vec3(0.95, 0.97, 1.0) * edgeBand * pow(facing, 2.0) * 0.55;
    col *= 1.0 - edgeBand * pow(1.0 - facing, 2.0) * 0.42;
    // Chromatic fringe right at the rim (orange/blue as in the reference).
    float fringe = smoothstep(3.5, 0.8, inside);
    col.r += 0.11 * fringe * pow(facing, 1.5);
    col.g += 0.04 * fringe * pow(facing, 1.5);
    col.b += 0.11 * fringe * pow(1.0 - facing, 1.5);
    float rim = smoothstep(1.8, 0.4, inside) * smoothstep(-0.5, 0.5, inside);
    col += vec3(1.0, 1.0, 1.0) * rim * (0.22 + 0.45 * pow(facing, 1.6));
    // No top sheen: it fogs the glass. Only press feedback adds a soft glow.
    col += vec3(0.10 * uPress, 0.10 * uPress, 0.10 * uPress);
    float alpha = smoothstep(0.75, -0.75, dist);
    vec3 outc = clamp(col, vec3(0.0, 0.0, 0.0), vec3(1.0, 1.0, 1.0));
    return half4(outc * alpha, alpha);
}
"""
}
