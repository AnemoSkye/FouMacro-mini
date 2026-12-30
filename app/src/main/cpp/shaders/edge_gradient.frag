#version 450

layout(set = 0, binding = 0) uniform sampler2D uBlurTex;

layout(push_constant) uniform CompositePC {
    vec4 edgeTop;  // x=heightNorm, y=intensity, z=pad, w=pad
    vec4 edgeBot;  // x=heightNorm, y=intensity, z=pad, w=pad
    vec4 edgeTint; // r, g, b, a
} pc;

layout(location = 0) in vec2 vUv;
layout(location = 0) out vec4 fragColor;

void main() {
    vec2 uv = clamp(vUv, vec2(0.001), vec2(0.999));

    float topH = max(pc.edgeTop.x, 0.0001);
    float topInt = clamp(pc.edgeTop.y, 0.0, 1.0);
    float topT = clamp(1.0 - uv.y / topH, 0.0, 1.0);
    float topMask = pow(smoothstep(0.0, 1.0, topT), 1.35) * topInt;

    float botH = max(pc.edgeBot.x, 0.0001);
    float botInt = clamp(pc.edgeBot.y, 0.0, 1.0);
    float botT = clamp((uv.y - (1.0 - botH)) / botH, 0.0, 1.0);
    float botMask = pow(smoothstep(0.0, 1.0, botT), 1.35) * botInt;

    float mask = max(topMask, botMask);
    if (mask <= 0.004) discard;

    // 5-tap creamy bokeh sample matching iOS 27 progressive blur + color gradient
    vec2 o = vec2(0.009, 0.005);
    vec3 blurCol = texture(uBlurTex, uv).rgb * 0.44
                 + texture(uBlurTex, clamp(uv + o, vec2(0.001), vec2(0.999))).rgb * 0.14
                 + texture(uBlurTex, clamp(uv - o, vec2(0.001), vec2(0.999))).rgb * 0.14
                 + texture(uBlurTex, clamp(uv + vec2(o.x, -o.y), vec2(0.001), vec2(0.999))).rgb * 0.14
                 + texture(uBlurTex, clamp(uv + vec2(-o.x, o.y), vec2(0.001), vec2(0.999))).rgb * 0.14;

    // Blend richer atmospheric frost tint toward the bottom edge
    float tintStrength = clamp(pc.edgeTint.a * mix(0.45, 1.0, botT), 0.0, 0.90);
    vec3 outRgb = mix(blurCol, pc.edgeTint.rgb, tintStrength * mask);
    float alpha = clamp(mask * 0.94, 0.0, 0.94);

    fragColor = vec4(clamp(outRgb, 0.0, 1.0), alpha);
}
