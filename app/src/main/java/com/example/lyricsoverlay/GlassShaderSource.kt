package com.example.lyricsoverlay

// AGSL (SkSL) source for the Android 13+ RuntimeShader glass path.
// Port of Apple's Liquid Glass glassBackground filter (glass.frag + optics/recipe.ts
// from the liquid-glass source), adapted so the backdrop is the app's own procedural
// velvet evaluated at the refracted coordinates:
//  - inside the glass the page is bent in from the edge (inner bend) and the rim
//    pulls the page outwards (outer bend), so the background visibly warps around
//    the shape like a real lens;
//  - the face is toned with the recipe's luma/saturation matrix (smoked dark glass
//    on dark pages, lighter glass on light pages);
//  - a hairline rim and top/bottom highlight lobes add the wet specular edge;
//  - only on Android 13+ FULL tier. Other tiers use the Canvas GlassPainter.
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
uniform float2 uSize;      // view size, device pixels
uniform float2 uOffset;    // view top-left in the velvet host, device pixels
uniform float2 uScreen;    // velvet host size, device pixels
uniform float3 uColA;
uniform float3 uColB;
uniform float uPhase;
uniform float uVelvet;
uniform float uPixel;      // CSS px (dp) per device pixel
uniform float uRadius;     // corner radius, dp
uniform float uPress;
// Apple Liquid Glass recipe inputs (regular material, see optics/recipe.ts).
uniform float uInnerAmount;
uniform float uInnerHeight;
uniform float uOuterAmount;
uniform float uOuterHeight;
uniform float uOuterOpacity;
uniform float uMaxLuma;
uniform float4 uFace0;
uniform float4 uFace1;
uniform float4 uFace2;
uniform float uRimAmount;
uniform float uRimHeight;
uniform float uRimSpread;
uniform float uRimOffset;
uniform float uRimBias;
uniform float uHighlight;
uniform float uHighlightSpread;
uniform float uHighlightSaturation;
uniform float uHighlightGain;
uniform float uHighlightLift;
$VELVET_FUNCS

const vec3 LUMA = vec3(0.2126, 0.7152, 0.0722);

float unit(float v) { return clamp(v, 0.0, 1.0); }

vec3 applyM(vec3 c, vec4 r0, vec4 r1, vec4 r2) {
    vec4 v = vec4(c, 1.0);
    return vec3(dot(r0, v), dot(r1, v), dot(r2, v));
}

float sdRound(vec2 p, vec2 halfSize, float r) {
    vec2 q = abs(p) - halfSize + vec2(r);
    return length(max(q, vec2(0.0))) + min(max(q.x, q.y), 0.0) - r;
}

vec2 sdNormal(vec2 q, vec2 halfSize, float r) {
    float e = 0.5;
    vec2 n = vec2(
        sdRound(q + vec2(e, 0.0), halfSize, r) - sdRound(q - vec2(e, 0.0), halfSize, r),
        sdRound(q + vec2(0.0, e), halfSize, r) - sdRound(q - vec2(0.0, e), halfSize, r)
    );
    return normalize(n + vec2(1e-5, 1e-5));
}

// The page behind the glass at a local point (dp), sampled from the live velvet.
vec3 page(vec2 local) {
    if (uVelvet < 0.5) {
        return vec3(0.055, 0.06, 0.065);
    }
    vec2 dev = uOffset + local / max(uPixel, 1e-4);
    vec2 uv = dev / max(uScreen, vec2(1.0));
    uv.y = 1.0 - uv.y;
    uv = clamp(uv, vec2(0.0), vec2(1.0));
    return velvetColor(uv, uScreen, uPhase, uColA, uColB);
}

// A quarter circle's worth of bend, strongest at the edge and gone at height.
float bend(float depth, float amount, float height) {
    float s = unit(depth / max(height, 0.001));
    return amount * (1.0 - sqrt((2.0 - s) * s));
}

float shine(float value, float amount) {
    return value / ((1.0 - value) * (1.0 / amount - 2.0) + 1.0);
}

float lobe(float depth, float height, float cosine, float facing, bool hard) {
    float t = unit(depth / max(height, 0.001));
    float band = hard ? mix(t < 1.0 ? 1.0 : 0.0, 1.0 - t, 0.75) : 1.0 - t;
    band *= unit(depth / uPixel + 0.5) * unit((height - depth) / uPixel + 0.5);
    return band * unit((facing - cosine) / max(1.0 - cosine, 1e-4));
}

float rim(float distance, vec2 normal) {
    float height = uRimHeight;
    if (height <= 0.0) return 0.0;
    float shifted = distance + uRimOffset;
    float depth = -shifted;
    bool stroke = uRimOffset < 0.0 && abs(height + uRimOffset) < 0.001;
    float covered = unit(0.5 - distance / uPixel);
    float radial = 1.0;
    float inner = 1.0 - covered;
    if (!stroke) {
        float t = 1.0 - unit(depth / height);
        radial = mix(t != 0.0 ? 1.0 : 0.0, t, 0.75);
        inner = unit((shifted + height) / uPixel + 0.5);
    }
    float envelope = radial * inner * unit(depth / uPixel + 0.5);
    float cosine = cos(uRimSpread);
    vec2 lobes = clamp((vec2(normal.x, -normal.x) - vec2(cosine)) / max(1.0 - cosine, 1e-4), vec2(0.0), vec2(1.0)) * envelope;
    return shine(lobes.x, uRimAmount) + shine(lobes.y, uRimAmount);
}

vec3 tone(vec3 c) {
    float complement = 1.0 - unit(uMaxLuma);
    if (complement > 0.0) {
        float luma = dot(LUMA, c);
        float scale = unit(1.0 - luma * complement);
        c = mix(vec3(scale * luma), scale * c, 1.0 + 0.3 * (1.0 - scale));
    }
    return applyM(c, uFace0, uFace1, uFace2);
}

vec3 deepen(vec3 c, float hairline) {
    return c * (1.0 + uRimBias * hairline * (3.0 - 2.0 * c));
}

half4 main(float2 coord) {
    float pixel = uPixel;
    vec2 size = uSize * pixel;
    vec2 halfSize = size * 0.5;
    vec2 p = coord * pixel;
    vec2 q = p - halfSize;
    float r = min(uRadius, min(halfSize.x, halfSize.y));
    float distance = sdRound(q, halfSize, r);
    vec2 normal = sdNormal(q, halfSize, r);
    float covered = unit(0.5 - distance / pixel);
    if (covered <= 0.0) {
        return half4(0.0, 0.0, 0.0, 0.0);
    }

    float depth = -distance;

    // Face: bend the page in from the edge, then the outer pull, then tone it.
    float inner = bend(depth, uInnerAmount, uInnerHeight);
    vec3 c = page(p + inner * normal);

    if (uOuterOpacity > 0.0) {
        float outer = bend(depth, uOuterAmount, uOuterHeight);
        float edge = unit(distance + 1.0);
        c = mix(c, page(p + outer * normal), uOuterOpacity * edge);
    }

    c = tone(c);

    // Hairline rim (darkens the edge slightly, like the reference filter).
    float hairline = rim(distance, normal);
    if (hairline > 1e-5) {
        c = deepen(c, hairline);
    }

    // Top and bottom highlight lobes: brightens the edge and deepens its colour.
    if (uHighlight > 0.0 && distance < pixel) {
        float cosine = cos(uHighlightSpread);
        float soft = cos(uHighlightSpread * 0.65);
        float light = 0.0;
        light += shine(lobe(-distance, 1.0, cosine, normal.y, true), 0.5);
        light += shine(lobe(-distance, 1.0, cosine, -normal.y, true), 0.5);
        light += shine(lobe(-distance, 8.0, soft, normal.y, false), 0.5 * 0.15);
        light += shine(lobe(-distance, 8.0, soft, -normal.y, false), 0.5 * 0.15);
        light = unit(light * uHighlight);
        float luma = dot(c, LUMA);
        vec3 vivid = uHighlightSaturation * (c - luma) + uHighlightGain * luma + uHighlightLift;
        c = mix(c, clamp(vivid, vec3(0.0), vec3(1.0)), light);
    }

    if (uPress > 0.001) {
        c = mix(c, vec3(1.0), 0.10 * unit(uPress));
    }

    float a = covered;
    c = clamp(c, vec3(0.0), vec3(1.0));
    return half4(c * a, a);
}
"""
}
