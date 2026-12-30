#version 450

layout(set = 0, binding = 0) uniform sampler2D uSceneTex;
layout(set = 0, binding = 1) uniform sampler2D uBlurTex;
layout(set = 0, binding = 2) uniform sampler2D uMaskTex; // R=fill, G=rim, B=soft shadow

layout(push_constant) uniform ClockPC {
    vec4 rect;        // x, y, w, h
    vec4 res_lum_str; // resW, resH, clockLum, overlayStrength
    vec4 tint;        // r, g, b, opacity
    vec4 flags;       // x=glassRim, y=isDarkInk, z=refractionStrength, w=shadowStrength
} pc;

layout(location = 0) in vec2 vUv;
layout(location = 1) in vec2 vScreenUv;

layout(location = 0) out vec4 fragColor;

vec3 overlayBlend(vec3 base, vec3 top) {
    vec3 lo = 2.0 * base * top;
    vec3 hi = 1.0 - 2.0 * (1.0 - base) * (1.0 - top);
    return mix(lo, hi, step(vec3(0.5), base));
}

void main() {
    vec3 mask = texture(uMaskTex, vUv).rgb;
    float fillA = mask.r;
    float rimA = mask.g;
    float shdA = mask.b;

    // Compute screen-space gradient of glyph mask BEFORE any discard (Mali-G72 safe)
    vec2 gGrad = vec2(dFdx(fillA), dFdy(fillA));

    float opacity = clamp(pc.tint.a, 0.0, 1.0);
    if (opacity <= 0.002) discard;

    float glassRim = pc.flags.x;
    float isDarkInk = pc.flags.y;
    float refrStr = pc.flags.z;
    float shdStr = pc.flags.w;

    float lum = clamp(pc.res_lum_str.z, 0.0, 1.0);
    float darkBoost = 1.0 - clamp((lum - 0.06) / 0.36, 0.0, 1.0);
    float brightSky = clamp((lum - 0.62) / 0.28, 0.0, 1.0);
    vec3 tintRgb = pc.tint.rgb;
    float ovStr = clamp(pc.res_lum_str.w, 0.0, 1.0);

    // 1. Soft ambient depth shadow (pre-blurred in B channel)
    vec4 outAcc = vec4(0.0);
    if (isDarkInk < 0.5 && shdA > 0.002 && shdStr > 0.002) {
        float sa = clamp(shdA * shdStr * (1.0 + brightSky * 0.55) * opacity, 0.0, 0.45);
        outAcc = vec4(0.031, 0.063, 0.118, sa);
    }

    // 2. Crisp subtitle mode (non-glass OVERLAY-tinted text)
    if (glassRim < 0.5) {
        float a = fillA * opacity;
        if (a > 0.002) {
            vec3 sharp = texture(uSceneTex, clamp(vScreenUv, vec2(0.001), vec2(0.999))).rgb;
            vec3 ov = overlayBlend(sharp, tintRgb);
            vec3 blended = mix(sharp, ov, ovStr * 0.55);
            float floorAlpha = (isDarkInk > 0.5) ? 0.86 : clamp(0.76 + darkBoost * 0.20, 0.72, 0.96);
            vec3 finalRgb = mix(blended, tintRgb, floorAlpha);
            float outA = a + outAcc.a * (1.0 - a);
            vec3 outRgb = (finalRgb * a + outAcc.rgb * outAcc.a * (1.0 - a)) / max(outA, 0.0001);
            outAcc = vec4(outRgb, outA);
        }
        if (outAcc.a <= 0.002) discard;
        fragColor = outAcc;
        return;
    }

    // 3. Liquid Glass Hero Clock mode (1.035x optical magnification + edge refraction + dual OVERLAY + rim)
    if (fillA > 0.002) {
        vec2 rectCenterUv = (pc.rect.xy + pc.rect.zw * 0.5) / max(pc.res_lum_str.xy, vec2(1.0));
        vec2 magUv = rectCenterUv + (vScreenUv - rectCenterUv) / 1.035;
        vec2 bevelRefr = -gGrad * (refrStr * 0.014);
        vec2 sampleUv = clamp(magUv + bevelRefr, vec2(0.002), vec2(0.998));

        // Subtle chromatic crystal dispersion right along glyph bevel edges
        float edgeMag = clamp(length(gGrad) * 2.5, 0.0, 1.0);
        vec2 disp = -gGrad * (refrStr * 0.0038 * edgeMag);
        float cR = texture(uBlurTex, clamp(sampleUv + disp, vec2(0.002), vec2(0.998))).r;
        float cG = texture(uBlurTex, sampleUv).g;
        float cB = texture(uBlurTex, clamp(sampleUv - disp, vec2(0.002), vec2(0.998))).b;
        vec3 backCol = vec3(cR, cG, cB);

        // Primary OVERLAY blend with adaptive clock tint
        if (ovStr > 0.005) {
            vec3 ov1 = overlayBlend(backCol, tintRgb);
            backCol = mix(backCol, ov1, ovStr);
            if (isDarkInk < 0.5) {
                // Second softer white OVERLAY pass lifts cloud luminosity through crystal digits
                vec3 ov2 = overlayBlend(backCol, vec3(1.0));
                backCol = mix(backCol, ov2, ovStr * 0.52);
            }
        }

        // Adaptive frosted crystal vertical interior gradient (matches WeatherOverlayTextView.kt)
        float topA, botA;
        if (isDarkInk > 0.5) {
            topA = clamp(0.38 + brightSky * 0.24, 0.32, 0.66);
            botA = clamp(0.26 + brightSky * 0.20, 0.22, 0.54);
        } else {
            topA = clamp(0.34 + darkBoost * 0.30 - brightSky * 0.06, 0.24, 0.68);
            botA = clamp(0.22 + darkBoost * 0.26, 0.18, 0.56);
        }
        float midA = (topA + botA) * 0.46;
        float gradA = (vUv.y < 0.5)
            ? mix(topA, midA, vUv.y * 2.0)
            : mix(midA, botA, (vUv.y - 0.5) * 2.0);
        vec3 glassRgb = mix(backCol, tintRgb, gradA);

        // Soft upper internal specular sheen inside digits
        glassRgb += vec3((1.0 - smoothstep(0.0, 0.36, vUv.y)) * (isDarkInk > 0.5 ? 0.05 : 0.12));

        float fa = fillA * opacity;
        float outA = fa + outAcc.a * (1.0 - fa);
        vec3 outRgb = (clamp(glassRgb, 0.0, 1.0) * fa + outAcc.rgb * outAcc.a * (1.0 - fa)) / max(outA, 0.0001);
        outAcc = vec4(outRgb, outA);
    }

    // 4. Crisp luminous Liquid Glass specular rim stroke around every digit & colon dot
    if (rimA > 0.002) {
        vec3 rimCol;
        float rimStrength;
        if (isDarkInk > 0.5) {
            float topW = 1.0 - smoothstep(0.0, 0.45, vUv.y);
            float botW = smoothstep(0.55, 1.0, vUv.y);
            rimCol = mix(tintRgb, vec3(1.0), max(topW, botW * 0.85));
            rimStrength = mix(0.47, 0.70, max(topW, botW));
        } else {
            float rimTop = clamp(0.76 + darkBoost * 0.14, 0.0, 0.92);
            float rimMid = clamp(0.38 + darkBoost * 0.14, 0.0, 0.65);
            float rimBot = clamp(0.58 + darkBoost * 0.12, 0.0, 0.78);
            rimCol = mix(tintRgb, vec3(1.0), (vUv.y < 0.5) ? (1.0 - vUv.y * 2.0) : ((vUv.y - 0.5) * 2.0));
            rimStrength = (vUv.y < 0.5)
                ? mix(rimTop, rimMid, vUv.y * 2.0)
                : mix(rimMid, rimBot, (vUv.y - 0.5) * 2.0);
        }
        float ra = clamp(rimA * rimStrength * opacity, 0.0, 0.96);
        float outA = ra + outAcc.a * (1.0 - ra);
        vec3 outRgb = (clamp(rimCol, 0.0, 1.0) * ra + outAcc.rgb * outAcc.a * (1.0 - ra)) / max(outA, 0.0001);
        outAcc = vec4(outRgb, outA);
    }

    if (outAcc.a <= 0.002) discard;
    fragColor = outAcc;
}
