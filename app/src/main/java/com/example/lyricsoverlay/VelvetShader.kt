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

// AGSL (SkSL) source for the Android 13+ RuntimeShader glass path.
object GlassShaderSource {
    // Clear liquid glass: the body is fully transparent, so the screen behind
    // shows through untouched. Depth comes only from the edge: a thin bright
    // rim, a specular band, an inner shadow and a small chromatic fringe.
    // No background is drawn inside the glass.
    val GLASS: String = """
uniform float2 uSize;
uniform float uRadius;
uniform float uPress;

float sdRound(vec2 p, vec2 halfSize, float r) {
    vec2 q = abs(p) - halfSize + vec2(r, r);
    return length(max(q, vec2(0.0, 0.0))) + min(max(q.x, q.y), 0.0) - r;
}

half4 main(float2 coord) {
    vec2 center = uSize * 0.5;
    float dist = sdRound(coord - center, uSize * 0.5, uRadius);
    if (dist > 0.75) {
        return half4(0.0, 0.0, 0.0, 0.0);
    }
    float inside = max(-dist, 0.0);
    vec2 n = normalize(coord - center + vec2(0.0001, 0.0001));
    float facing = clamp(0.5 + 0.5 * (-n.x * 0.55 - n.y * 0.75), 0.0, 1.0);
    float edge = smoothstep(0.75, -0.75, dist);
    float shortSide = min(uSize.x, uSize.y);
    float rimW = max(shortSide * 0.012, 2.0);
    float bandW = max(shortSide * 0.045, 7.0);

    // Premultiplied layers, edge over edge.
    // 1. Inner shadow on the side away from the light.
    float sa = exp(-inside / bandW) * pow(1.0 - facing, 2.0) * 0.50;
    vec4 acc = vec4(0.0, 0.0, 0.0, sa);
    // 2. Specular light band on the lit side.
    float la = exp(-inside / (bandW * 0.7)) * pow(facing, 2.0) * 0.55;
    acc = vec4(1.0, 1.0, 1.0, la) + acc * (1.0 - la);
    // 3. Chromatic fringe just inside the rim: warm near the light, cool away.
    float fr = smoothstep(rimW * 2.2, rimW * 0.5, inside) * edge;
    float fa = fr * pow(facing, 1.6) * 0.70;
    acc = vec4(1.0, 0.58, 0.18, fa) + acc * (1.0 - fa);
    float fb = fr * pow(1.0 - facing, 1.6) * 0.60;
    acc = vec4(0.25, 0.55, 1.0, fb) + acc * (1.0 - fb);
    // 4. Thin white rim.
    float ra = smoothstep(rimW, rimW * 0.2, inside) * (0.30 + 0.55 * pow(facing, 1.5));
    acc = vec4(1.0, 1.0, 1.0, ra) + acc * (1.0 - ra);
    // 5. Soft press glow.
    float pa = 0.10 * uPress;
    acc = vec4(1.0, 1.0, 1.0, pa) + acc * (1.0 - pa);

    float a = clamp(acc.a * edge, 0.0, 1.0);
    vec3 c = clamp(acc.rgb * edge, vec3(0.0, 0.0, 0.0), vec3(1.0, 1.0, 1.0));
    return half4(c, a);
}
"""
}
