#version 450

layout(set = 0, binding = 0) uniform sampler2D uBlurTex;

layout(push_constant) uniform DepthScrimPC {
    vec4 params; // x=depthBlurFactor, y=dimAlpha, z=pad, w=pad
} pc;

layout(location = 0) in vec2 vUv;
layout(location = 0) out vec4 fragColor;

void main() {
    float alpha = clamp(pc.params.x, 0.0, 1.0);
    if (alpha <= 0.002) discard;
    vec3 blurCol = texture(uBlurTex, clamp(vUv, vec2(0.001), vec2(0.999))).rgb;
    vec3 dimmed = mix(blurCol, vec3(0.024, 0.047, 0.094), clamp(pc.params.y, 0.0, 0.85));
    fragColor = vec4(clamp(dimmed, 0.0, 1.0), alpha);
}
