#version 450

layout(location = 0) in vec2 vUv;
layout(location = 0) out vec4 fragColor;

layout(push_constant) uniform SkyPC {
    vec4 topColor_midStop; // rgb = topColor, a = midStop
    vec4 midColor_time;    // rgb = midColor, a = time
    vec4 botColor_glitch;  // rgb = botColor, a = glitchAmount
} pc;

float hash12(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

void main() {
    // Vulkan UV origin is top-left: yTop = 0 at top, 1 at bottom.
    float yTop = clamp(vUv.y, 0.0, 1.0);
    float m = clamp(pc.topColor_midStop.a, 0.05, 0.95);
    vec3 topColor = pc.topColor_midStop.rgb;
    vec3 midColor = pc.midColor_time.rgb;
    vec3 botColor = pc.botColor_glitch.rgb;
    float uTime = pc.midColor_time.a;
    float uGlitchAmount = pc.botColor_glitch.a;

    vec3 col;
    if (yTop <= m) {
        col = mix(topColor, midColor, yTop / m);
    } else {
        col = mix(midColor, botColor, (yTop - m) / (1.0 - m));
    }

    if (uGlitchAmount > 0.01) {
        float uvY = 1.0 - yTop;
        float tSlice = floor(uTime * 11.0);
        float band = floor(uvY * 42.0);
        float r = hash12(vec2(band, tSlice));
        float scan = 0.025 * sin(uvY * 900.0 + uTime * 30.0);
        col += vec3(0.0, scan * 0.8, scan) * uGlitchAmount;
        if (r > 0.968) {
            float hueSel = hash12(vec2(band * 3.1, tSlice + 7.0));
            vec3 barCol = hueSel < 0.35 ? vec3(0.18, 0.95, 0.52)
                        : hueSel < 0.70 ? vec3(0.05, 0.85, 1.0)
                        : vec3(1.0, 0.15, 0.55);
            float mask = step(0.12, fract(vUv.x * 3.0 + r * 17.0));
            col = mix(col, barCol * 0.55, mask * uGlitchAmount * 0.85);
        }
        vec2 block = floor(vec2(vUv.x, uvY) * vec2(26.0, 54.0));
        float br = hash12(block + floor(uTime * 14.0));
        if (br > 0.992) {
            col += vec3(0.25, 0.95, 0.65) * 0.32 * uGlitchAmount;
        }
    }

    float dither = (hash12(gl_FragCoord.xy + fract(uTime)) - 0.5) * (1.0 / 255.0);
    fragColor = vec4(clamp(col + dither, 0.0, 1.0), 1.0);
}
