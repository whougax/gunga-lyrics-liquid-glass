package com.example.lyricsoverlay

// AGSL (SkSL) source for the Android 13+ RuntimeShader glass path.
// Clear liquid glass, shaped like a water droplet:
//  - the middle of the glass is fully transparent, so the real background
//    behind it shows through untouched;
//  - near the rim the background bends (refraction) with a soft lens falloff;
//  - the lit top-left edge carries a reflection and a bright glint;
//  - the opposite edge has an inner shadow and a cool dispersion fringe,
//    which gives the glass 3D depth.
// The velvet backdrop is sampled only when the glass sits over the app's
// velvet background (uVelvet = 1), and it is sampled at the glass position
// with the same clock, so it matches the page background exactly instead of
// playing its own copy inside the glass.
object GlassShaderSource {
    private const val VELVET_FUNCS = """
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
    vec3 caus = mix(base, vec3(1.0), 0.42);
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
    vtw = pow(max(vtw, 0.0), 14.0);
    float vsp = vpresent * vtw * smoothstep(0.11, 0.0, length(vcf));
    col += vec3(1.0, 1.0, 1.0) * vsp * 0.9 * mix(0.35, 1.0, centre);
    return clamp(col, vec3(0.0), vec3(1.0));
}
"""

    val GLASS: String = """
uniform float2 uSize;
uniform float2 uOffset;
uniform float2 uScreen;
uniform float uRadius;
uniform float uPress;
uniform float uPhase;
uniform float3 uColA;
uniform float3 uColB;
uniform float uVelvet;
$VELVET_FUNCS

void over(inout vec4 acc, vec3 rgb, float a) {
    a = clamp(a, 0.0, 1.0);
    acc.rgb = rgb * a + acc.rgb * (1.0 - a);
    acc.a = a + acc.a * (1.0 - a);
}

float sdRound(vec2 p, vec2 halfSize, float r) {
    vec2 q = abs(p) - halfSize + vec2(r, r);
    return length(max(q, vec2(0.0, 0.0))) + min(max(q.x, q.y), 0.0) - r;
}

vec3 velvetAt(vec2 local) {
    vec2 s = local + uOffset;
    vec2 uv = s / max(uScreen, vec2(1.0, 1.0));
    uv.y = 1.0 - uv.y;
    uv = clamp(uv, vec2(0.0, 0.0), vec2(1.0, 1.0));
    return velvetColor(uv, uScreen, uPhase, uColA, uColB);
}

half4 main(float2 coord) {
    vec2 center = uSize * 0.5;
    vec2 halfSize = uSize * 0.5;
    float dist = sdRound(coord - center, halfSize, uRadius);
    if (dist > 0.75) {
        return half4(0.0, 0.0, 0.0, 0.0);
    }
    float inside = max(-dist, 0.0);
    float shortSide = min(uSize.x, uSize.y);
    float rimW = max(shortSide * 0.010, 1.8);
    float lensW = max(shortSide * 0.24, 14.0);

    // Outward edge normal from the rounded-rect signed distance.
    float e = 1.0;
    vec2 nrm = vec2(
        sdRound(coord + vec2(e, 0.0) - center, halfSize, uRadius) - sdRound(coord - vec2(e, 0.0) - center, halfSize, uRadius),
        sdRound(coord + vec2(0.0, e) - center, halfSize, uRadius) - sdRound(coord - vec2(0.0, e) - center, halfSize, uRadius)
    );
    nrm = normalize(nrm + vec2(0.0001, 0.0001));
    // Light comes from the top-left.
    float lit = clamp(0.5 + 0.5 * (nrm.x * -0.55 + nrm.y * -0.75), 0.0, 1.0);
    float edge = 1.0 - smoothstep(-0.75, 0.75, dist);

    // 1. Edge refraction (water droplet lens). Zero in the middle of the glass.
    float t = clamp(1.0 - inside / lensW, 0.0, 1.0);
    float bend = t * t * (3.0 - 2.0 * t);
    float shift = bend * lensW * 0.95;
    vec4 acc = vec4(0.0, 0.0, 0.0, 0.0);
    if (uVelvet > 0.5) {
        vec3 bg = velvetAt(coord - nrm * shift);
        float ba = smoothstep(0.0, 0.30, t) * 0.96;
        over(acc, bg, ba);
    }

    // 2. Reflection: soft sheen on the lit edge.
    float sheen = exp(-inside / (lensW * 0.42)) * pow(lit, 3.0) * 0.20;
    over(acc, vec3(1.0), sheen);

    // 3. Depth: dark inner band on the side away from the light.
    float shade = exp(-inside / (lensW * 0.50)) * pow(1.0 - lit, 2.0) * 0.40;
    over(acc, vec3(0.0), shade);

    // 4. Caustic light line just inside the lit rim.
    float caust = exp(-pow((inside - rimW * 3.2) / (rimW * 2.2), 2.0)) * pow(lit, 1.5) * 0.30;
    over(acc, vec3(1.0), caust);

    // 5. Chromatic fringe right at the rim: warm near the light, cool away.
    float fr = (1.0 - smoothstep(rimW * 0.4, rimW * 3.0, inside)) * edge;
    float fa = fr * pow(lit, 1.6) * 0.50;
    over(acc, vec3(1.0, 0.56, 0.16), fa);
    float fb = fr * pow(1.0 - lit, 1.6) * 0.46;
    over(acc, vec3(0.22, 0.52, 1.0), fb);

    // 6. Thin white rim, brightest on the lit side.
    float ra = (1.0 - smoothstep(rimW * 0.25, rimW, inside)) * (0.28 + 0.62 * pow(lit, 1.8));
    over(acc, vec3(1.0), ra);

    // 7. Small water-drop glint on the lit rim.
    float glint = (1.0 - smoothstep(rimW * 1.2, rimW * 4.5, inside)) * smoothstep(0.90, 0.995, lit) * 0.55;
    over(acc, vec3(1.0), glint);

    // 8. Soft press glow.
    float pa = 0.08 * uPress;
    over(acc, vec3(1.0), pa);

    // AGSL output is premultiplied: rgb must be scaled by alpha.
    float a = clamp(acc.a * edge, 0.0, 1.0);
    vec3 c = clamp(acc.rgb * edge, vec3(0.0, 0.0, 0.0), vec3(a));
    return half4(c, a);
}
"""
}
