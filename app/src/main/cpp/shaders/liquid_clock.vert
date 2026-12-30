#version 450

layout(push_constant) uniform ClockPC {
    vec4 rect;        // x, y, w, h (top-left pixel coords)
    vec4 res_lum_str; // resW, resH, clockLum, overlayStrength
    vec4 tint;        // r, g, b, opacity
    vec4 flags;       // x=glassRim, y=isDarkInk, z=refractionStrength, w=shadowStrength
} pc;

layout(location = 0) out vec2 vUv;
layout(location = 1) out vec2 vScreenUv;

void main() {
    vec2 t = vec2(
        ((gl_VertexIndex & 1) == 0) ? 0.0 : 1.0,
        ((gl_VertexIndex & 2) == 0) ? 0.0 : 1.0
    );
    vec2 px = pc.rect.xy + t * pc.rect.zw;
    vec2 screenUv = px / max(pc.res_lum_str.xy, vec2(1.0));
    vUv = t;
    vScreenUv = screenUv;
    gl_Position = vec4(screenUv * 2.0 - 1.0, 0.0, 1.0);
}
