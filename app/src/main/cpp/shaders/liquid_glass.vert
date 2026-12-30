#version 450

struct GlassSurface {
    vec4 rect;         // x, y, w, h (top-left pixel coords)
    vec4 rect2;        // x2, y2, w2, h2 (optional second pill for SDF smooth-union morph)
    vec4 clipRect;     // left, top, right, bottom (pixels)
    vec4 tint;         // r, g, b, a (pill 1)
    vec4 borderColor;  // r, g, b, a (pill 1)
    vec4 tint2;        // r, g, b, a (pill 2, negative a = inherit pill 1)
    vec4 borderColor2; // r, g, b, a (pill 2, negative a = inherit pill 1)
    vec4 style;        // cornerRadiusPx, overlayAlpha, refractionStrength, specularStrength
    vec4 morphParams;  // smoothK, cornerRadius2Px, opacity, chromaticAberration
    vec4 extra;        // blurMix, shadowStrength, flags, zLayer
};

layout(set = 1, binding = 0, std430) readonly buffer GlassBuffer {
    GlassSurface surfaces[];
} uGlass;

layout(push_constant) uniform GlassPC {
    vec2 resolution;
    uint baseIndex;
    uint pad;
} pc;

layout(location = 0) out vec2 vPx;
layout(location = 1) flat out uint vIdx;

void main() {
    uint idx = pc.baseIndex + uint(gl_InstanceIndex);
    GlassSurface s = uGlass.surfaces[idx];

    vec2 bMin = s.rect.xy;
    vec2 bMax = s.rect.xy + s.rect.zw;
    if (s.rect2.z > 0.5 && s.rect2.w > 0.5) {
        bMin = min(bMin, s.rect2.xy);
        bMax = max(bMax, s.rect2.xy + s.rect2.zw);
    }

    // Expand quad for soft ambient shadow + anti-aliased edge
    float expand = (s.extra.y > 0.01) ? 26.0 : 4.0;
    bMin -= vec2(expand);
    bMax += vec2(expand);

    vec2 t = vec2(
        ((gl_VertexIndex & 1) == 0) ? 0.0 : 1.0,
        ((gl_VertexIndex & 2) == 0) ? 0.0 : 1.0
    );
    vec2 px = mix(bMin, bMax, t);
    vPx = px;
    vIdx = idx;

    vec2 ndc = (px / max(pc.resolution, vec2(1.0))) * 2.0 - 1.0;
    gl_Position = vec4(ndc, 0.0, 1.0);
}
