#version 450

layout(set = 0, binding = 0) uniform sampler2D uTex;

layout(location = 0) in vec2 vUv;
layout(location = 1) in vec4 vTint;
layout(location = 2) in vec4 vParams; // x=rot, y=premultiply, z=useLumaAsAlpha, w=alphaBoost

layout(location = 0) out vec4 fragColor;

void main() {
    vec4 tex = texture(uTex, vUv);
    float baseA = vParams.z > 0.5
        ? dot(tex.rgb, vec3(0.299, 0.587, 0.114)) * tex.a * vTint.a
        : tex.a * vTint.a;
    float a = clamp(baseA * vParams.w, 0.0, 1.0);
    if (a < 0.004) discard;
    vec3 rgb = tex.rgb * vTint.rgb;
    if (vParams.y > 0.5) {
        fragColor = vec4(rgb * a, a);
    } else {
        fragColor = vec4(rgb, a);
    }
}
