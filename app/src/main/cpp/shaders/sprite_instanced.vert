#version 450

struct SpriteInstance {
    vec4 centerSize; // cx, cy, w, h
    vec4 uvRect;     // u0, v0, uw, vh
    vec4 tint;       // r, g, b, a
    vec4 params;     // rotation, premultiply, useLumaAsAlpha, alphaBoost
};

layout(set = 1, binding = 0, std430) readonly buffer SpriteBuffer {
    SpriteInstance instances[];
} uSprites;

layout(push_constant) uniform SpritePC {
    vec2 resolution;
    uint baseInstance;
    uint pad;
} pc;

layout(location = 0) out vec2 vUv;
layout(location = 1) out vec4 vTint;
layout(location = 2) out vec4 vParams;

void main() {
    SpriteInstance inst = uSprites.instances[pc.baseInstance + uint(gl_InstanceIndex)];
    vec2 corner = vec2(
        ((gl_VertexIndex & 1) == 0) ? -1.0 : 1.0,
        ((gl_VertexIndex & 2) == 0) ? -1.0 : 1.0
    );
    vec2 localUv = corner * 0.5 + 0.5;
    vUv = inst.uvRect.xy + localUv * inst.uvRect.zw;
    vTint = inst.tint;
    vParams = inst.params;

    vec2 local = corner * inst.centerSize.zw * 0.5;
    float ang = inst.params.x;
    float c = cos(ang);
    float s = sin(ang);
    vec2 rot = vec2(local.x * c - local.y * s, local.x * s + local.y * c);
    vec2 px = inst.centerSize.xy + rot;
    vec2 ndc = (px / pc.resolution) * 2.0 - 1.0;
    gl_Position = vec4(ndc, 0.0, 1.0);
}
