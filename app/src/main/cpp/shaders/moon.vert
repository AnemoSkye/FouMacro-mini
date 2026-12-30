#version 450

layout(push_constant) uniform MoonPC {
    vec4 centerSize;       // cx, cy, w, h
    vec4 res_rot_brighten; // resW, resH, rot, brightenDarks
    vec4 tint;             // r, g, b, a
} pc;

layout(location = 0) out vec2 vUv;

void main() {
    vec2 corner = vec2(
        ((gl_VertexIndex & 1) == 0) ? -1.0 : 1.0,
        ((gl_VertexIndex & 2) == 0) ? -1.0 : 1.0
    );
    vUv = corner * 0.5 + 0.5;
    vec2 local = corner * pc.centerSize.zw * 0.5;
    float ang = pc.res_rot_brighten.z;
    float c = cos(ang);
    float s = sin(ang);
    vec2 rot = vec2(local.x * c - local.y * s, local.x * s + local.y * c);
    vec2 px = pc.centerSize.xy + rot;
    vec2 ndc = (px / pc.res_rot_brighten.xy) * 2.0 - 1.0;
    gl_Position = vec4(ndc, 0.0, 1.0);
}
