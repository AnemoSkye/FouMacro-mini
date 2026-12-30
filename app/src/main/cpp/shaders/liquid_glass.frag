#version 450

struct GlassSurface {
    vec4 rect;         // x, y, w, h
    vec4 rect2;        // x2, y2, w2, h2
    vec4 clipRect;     // left, top, right, bottom
    vec4 tint;         // r, g, b, a (pill 1)
    vec4 borderColor;  // r, g, b, a (pill 1)
    vec4 tint2;        // r, g, b, a (pill 2, negative a = inherit pill 1)
    vec4 borderColor2; // r, g, b, a (pill 2, negative a = inherit pill 1)
    vec4 style;        // cornerRadiusPx, overlayAlpha, refractionStrength, specularStrength
    vec4 morphParams;  // smoothK, cornerRadius2Px, opacity, chromaticAberration
    vec4 extra;        // blurMix, shadowStrength, flags, zLayer
};

layout(set = 0, binding = 0) uniform sampler2D uSceneTex;
layout(set = 0, binding = 1) uniform sampler2D uBlurTex;

layout(set = 1, binding = 0, std430) readonly buffer GlassBuffer {
    GlassSurface surfaces[];
} uGlass;

layout(push_constant) uniform GlassPC {
    vec2 resolution;
    uint baseIndex;
    uint pad;
} pc;

layout(location = 0) in vec2 vPx;
layout(location = 1) flat in uint vIdx;

layout(location = 0) out vec4 fragColor;

// Exact signed distance + analytical outward gradient for a rounded box
vec3 sdgRoundBox(vec2 p, vec2 b, float r) {
    vec2 q = abs(p) - b + vec2(r);
    vec2 sg = sign(p);
    float outside = length(max(q, 0.0));
    float inside = min(max(q.x, q.y), 0.0);
    float d = outside + inside - r;

    vec2 g;
    if (outside > 0.0001) {
        g = normalize(max(q, 0.0)) * sg;
    } else if (q.x > q.y) {
        g = vec2(sg.x, 0.0);
    } else {
        g = vec2(0.0, sg.y);
    }
    return vec3(d, g);
}

// Smooth polynomial min returning (distance, gradX, gradY, blendToB)
vec4 sminGrad(vec3 a, vec3 b, float k) {
    if (k <= 0.01) {
        return (a.x < b.x) ? vec4(a, 0.0) : vec4(b, 1.0);
    }
    float h = clamp(0.5 + 0.5 * (b.x - a.x) / k, 0.0, 1.0);
    float d = mix(b.x, a.x, h) - k * h * (1.0 - h);
    vec2 g = mix(b.yz, a.yz, h);
    float len = length(g);
    if (len > 0.0001) g /= len;
    return vec4(d, g, 1.0 - h);
}

vec3 overlayBlend(vec3 base, vec3 top) {
    vec3 lo = 2.0 * base * top;
    vec3 hi = 1.0 - 2.0 * (1.0 - base) * (1.0 - top);
    return mix(lo, hi, step(vec3(0.5), base));
}

vec3 sampleBackdrop(vec2 uv, float blurMix) {
    vec2 cuv = clamp(uv, vec2(0.001), vec2(0.999));
    vec3 blurred = texture(uBlurTex, cuv).rgb;
    if (blurMix >= 0.995) return blurred;
    vec3 sharp = texture(uSceneTex, cuv).rgb;
    return mix(sharp, blurred, blurMix);
}

void main() {
    GlassSurface s = uGlass.surfaces[vIdx];
    float opacity = clamp(s.morphParams.z, 0.0, 1.0);
    if (opacity <= 0.002) discard;

    if (vPx.x < s.clipRect.x || vPx.y < s.clipRect.y ||
        vPx.x > s.clipRect.z || vPx.y > s.clipRect.w) {
        discard;
    }

    uint flags = uint(s.extra.z + 0.5);
    float edgeFade = 1.0;
    if ((flags & 2u) != 0u) {
        float botFadePx = max(pc.resolution.y * 0.145, 140.0);
        float topFadePx = max(pc.resolution.y * 0.040, 44.0);
        edgeFade = smoothstep(0.0, botFadePx, s.clipRect.w - vPx.y)
                 * smoothstep(0.0, topFadePx, vPx.y - s.clipRect.y);
        if (edgeFade <= 0.002) discard;
    }
    opacity *= edgeFade;

    vec2 half1 = max(s.rect.zw * 0.5, vec2(0.5));
    vec2 center1 = s.rect.xy + half1;
    float r1 = clamp(s.style.x, 0.0, min(half1.x, half1.y));
    vec4 dgb = vec4(sdgRoundBox(vPx - center1, half1, r1), 0.0);

    float minY = s.rect.y;
    float maxY = s.rect.y + s.rect.w;
    float minX = s.rect.x;
    float maxX = s.rect.x + s.rect.z;

    bool hasSecond = (s.rect2.z > 0.5 && s.rect2.w > 0.5);
    if (hasSecond) {
        vec2 half2 = max(s.rect2.zw * 0.5, vec2(0.5));
        vec2 center2 = s.rect2.xy + half2;
        float r2 = clamp(s.morphParams.y, 0.0, min(half2.x, half2.y));
        vec3 dg2 = sdgRoundBox(vPx - center2, half2, r2);
        dgb = sminGrad(dgb.xyz, dg2, s.morphParams.x);
        minY = min(minY, s.rect2.y);
        maxY = max(maxY, s.rect2.y + s.rect2.w);
        minX = min(minX, s.rect2.x);
        maxX = max(maxX, s.rect2.x + s.rect2.z);
    }

    float d = dgb.x;
    vec2 normal = dgb.yz;
    float blendTo2 = dgb.w;

    vec4 tintUse = (hasSecond && s.tint2.a >= 0.0)
        ? mix(s.tint, s.tint2, blendTo2)
        : s.tint;
    vec4 borderUse = (hasSecond && s.borderColor2.a >= 0.0)
        ? mix(s.borderColor, s.borderColor2, blendTo2)
        : s.borderColor;

    float shadowStrength = s.extra.y;
    float bodyCov = 1.0 - smoothstep(-0.75, 0.75, d);
    vec4 shadowOut = vec4(0.0);
    if (shadowStrength > 0.005 && d > -0.5) {
        float sd = max(d - 1.0, 0.0);
        float dropMask = exp(-sd * 0.11) * shadowStrength * opacity;
        float yBias = clamp((vPx.y - minY) / max(maxY - minY, 1.0), 0.0, 1.0);
        float sAlpha = dropMask * mix(0.55, 1.0, yBias);
        shadowOut = vec4(0.02, 0.04, 0.08, clamp(sAlpha, 0.0, 0.34));
    }

    if (bodyCov <= 0.002) {
        if (shadowOut.a <= 0.002) discard;
        fragColor = shadowOut;
        return;
    }

    vec2 baseUv = vPx / max(pc.resolution, vec2(1.0));
    float blurMix = clamp(s.extra.x, 0.0, 1.0);
    float refrStrength = s.style.z;
    float chromAb = s.morphParams.w;

    vec3 backCol;
    if (refrStrength <= 0.001 && chromAb <= 0.001) {
        backCol = sampleBackdrop(baseUv, blurMix);
    } else {
        float bevelPx = clamp(min(s.rect.z, s.rect.w) * 0.28, 12.0, 44.0);
        float edgeT = smoothstep(-bevelPx, 0.0, d);
        float lensCurve = edgeT * edgeT;
        vec2 refrOffset = -normal * lensCurve * (refrStrength * 0.018);
        vec2 bodyUv = baseUv + refrOffset;

        if (chromAb > 0.001 && edgeT > 0.02) {
            vec2 disp = -normal * lensCurve * (chromAb * 0.0055);
            float cR = sampleBackdrop(bodyUv + disp, blurMix).r;
            float cG = sampleBackdrop(bodyUv, blurMix).g;
            float cB = sampleBackdrop(bodyUv - disp, blurMix).b;
            backCol = vec3(cR, cG, cB);
        } else {
            backCol = sampleBackdrop(bodyUv, blurMix);
        }
    }

    float overlayAlpha = clamp(s.style.y, 0.0, 1.0);
    if (overlayAlpha > 0.005) {
        vec3 ov = overlayBlend(backCol, vec3(1.0));
        backCol = mix(backCol, ov, overlayAlpha);
    }

    vec3 col = mix(backCol, tintUse.rgb, clamp(tintUse.a, 0.0, 1.0));

    float specStr = clamp(s.style.w, 0.0, 1.0);
    float normY = clamp((vPx.y - minY) / max(maxY - minY, 1.0), 0.0, 1.0);
    float microTopSheen = (1.0 - smoothstep(0.0, 0.22, normY)) * 0.045 * specStr;
    col += vec3(microTopSheen);

    float rimBaseA = borderUse.a;
    if (rimBaseA > 0.005) {
        float rimDist = abs(d + 0.65);
        float rimMask = 1.0 - smoothstep(0.0, 1.05, rimDist);
        float dirCatch = mix(1.12, 0.72, normY);
        float rimA = clamp(rimBaseA * dirCatch * rimMask, 0.0, 0.72);
        col = mix(col, borderUse.rgb, rimA);
    }

    vec4 glassOut = vec4(clamp(col, 0.0, 1.0), bodyCov * opacity);
    float outA = glassOut.a + shadowOut.a * (1.0 - glassOut.a);
    vec3 outRgb = (outA > 0.0001)
        ? (glassOut.rgb * glassOut.a + shadowOut.rgb * shadowOut.a * (1.0 - glassOut.a)) / outA
        : vec3(0.0);

    fragColor = vec4(outRgb, outA);
}
