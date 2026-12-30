#version 450

layout(set = 0, binding = 0) uniform sampler2D uSceneTex;
layout(set = 0, binding = 1) uniform sampler2D uBlurTex;

layout(push_constant) uniform CompositePC {
    vec4 edgeTop;  // x=heightNorm, y=intensity, z=pad, w=pad
    vec4 edgeBot;  // x=heightNorm, y=intensity, z=pad, w=pad
    vec4 edgeTint; // r, g, b, a
} pc;

layout(location = 0) in vec2 vUv;
layout(location = 0) out vec4 fragColor;

void main() {
    vec2 uv = clamp(vUv, 0.0, 1.0);
    vec3 col = texture(uSceneTex, uv).rgb;
    vec3 blurCol = texture(uBlurTex, uv).rgb;

    // Continuous per-pixel progressive edge blur + atmospheric scrim (replaces 14 bitmap bands)
    float topH = max(pc.edgeTop.x, 0.0001);
    float topInt = clamp(pc.edgeTop.y, 0.0, 1.0);
    float topFrac = clamp(1.0 - uv.y / topH, 0.0, 1.0);
    float topMask = pow(topFrac, 1.75) * topInt;

    float botH = max(pc.edgeBot.x, 0.0001);
    float botInt = clamp(pc.edgeBot.y, 0.0, 1.0);
    float botFrac = clamp((uv.y - (1.0 - botH)) / botH, 0.0, 1.0);
    float botMask = pow(botFrac, 1.75) * botInt;

    float edgeBlurAmt = clamp(max(topMask, botMask) * 0.96, 0.0, 1.0);
    col = mix(col, blurCol, edgeBlurAmt);

    float scrimMask = clamp(max(topMask, botMask) * pc.edgeTint.a, 0.0, 1.0);
    col = mix(col, pc.edgeTint.rgb, scrimMask);

    fragColor = vec4(clamp(col, 0.0, 1.0), 1.0);
}
