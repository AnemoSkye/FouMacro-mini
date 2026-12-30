#version 450

layout(set = 0, binding = 0) uniform sampler2D uTex;

layout(push_constant) uniform MoonPC {
    vec4 centerSize;
    vec4 res_rot_brighten;
    vec4 tint;
} pc;

layout(location = 0) in vec2 vUv;
layout(location = 0) out vec4 fragColor;

void main() {
    vec4 tex = texture(uTex, vUv);
    if (tex.a < 0.005) discard;
    float uBrightenDarks = pc.res_rot_brighten.w;
    float L = dot(tex.rgb, vec3(0.299, 0.587, 0.114));
    float w = smoothstep(0.01, 0.35, L);
    vec3 c1 = (tex.rgb + (1.0 - L) * uBrightenDarks * tex.a * w)
            * (1.0 - 0.333 * uBrightenDarks * w)
            * pc.tint.rgb;
    float a = tex.a * pc.tint.a;
    fragColor = vec4(clamp(c1, 0.0, 1.0) * a, a);
}
