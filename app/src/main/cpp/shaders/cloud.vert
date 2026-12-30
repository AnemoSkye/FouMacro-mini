#version 450

struct CloudDrawData {
    vec4 centerSize;          // cx, cy, w, h
    vec4 resTimeSeedTile;     // resW, resH, time, seed
    vec4 tileScrollThinGlow;  // tileX, scrollX, thinCloud, sunScreenGlow
    vec4 ambient_bright;      // ambR, ambG, ambB, brightness
    vec4 sunColor_useLit;     // sunR, sunG, sunB, useLighting
    vec4 fillColor_glitch;    // fillR, fillG, fillB, glitchMode
    vec4 rimColor_pad;        // rimR, rimG, rimB, 0
    vec4 sunDir_pad;          // dirX, dirY, dirZ, 0
    vec4 tint;                // r, g, b, a
    vec4 sunScreen_pad;       // scrX, scrY, 0, 0
};

layout(set = 1, binding = 0, std430) readonly buffer CloudBuffer {
    CloudDrawData clouds[];
} uClouds;

layout(push_constant) uniform CloudPC {
    uint cloudIdx;
} pc;

layout(location = 0) out vec2 vUv;
layout(location = 1) out vec2 vScreenUv;
layout(location = 2) flat out uint vIdx;

void main() {
    uint idx = pc.cloudIdx;
    CloudDrawData c = uClouds.clouds[idx];

    vec2 corner = vec2(
        ((gl_VertexIndex & 1) == 0) ? -1.0 : 1.0,
        ((gl_VertexIndex & 2) == 0) ? -1.0 : 1.0
    );
    vUv = corner * 0.5 + 0.5;

    vec2 res = c.resTimeSeedTile.xy;
    vec2 px = c.centerSize.xy + corner * c.centerSize.zw * 0.5;
    vScreenUv = px / res;
    vec2 ndc = vScreenUv * 2.0 - 1.0;

    vIdx = idx;
    gl_Position = vec4(ndc, 0.0, 1.0);
}
