#version 450

struct CloudDrawData {
    vec4 centerSize;
    vec4 resTimeSeedTile;
    vec4 tileScrollThinGlow;
    vec4 ambient_bright;
    vec4 sunColor_useLit;
    vec4 fillColor_glitch;
    vec4 rimColor_pad;
    vec4 sunDir_pad;
    vec4 tint;
    vec4 sunScreen_pad;
};

layout(set = 0, binding = 0) uniform sampler2D uPosTex;
layout(set = 0, binding = 1) uniform sampler2D uNegTex;

layout(set = 1, binding = 0, std430) readonly buffer CloudBuffer {
    CloudDrawData clouds[];
} uClouds;

layout(location = 0) in vec2 vUv;
layout(location = 1) in vec2 vScreenUv;
layout(location = 2) flat in uint vIdx;

layout(location = 0) out vec4 fragColor;

float hash12(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

vec3 evalCloud(CloudDrawData c, vec2 uv, out float alpha) {
    vec4 pos = texture(uPosTex, uv);
    alpha = pos.a;
    if (alpha < 0.004) return vec3(0.0);

    vec4 neg = texture(uNegTex, uv);

    mediump float useLighting = c.sunColor_useLit.w;
    mediump float brightness = c.ambient_bright.w;
    if (useLighting < 0.5) {
        return c.tint.rgb * brightness;
    }

    mediump vec3 pRaw = max(pos.rgb, vec3(0.0));
    mediump vec3 nRaw = max(neg.rgb, vec3(0.0));
    mediump vec3 pLin = pRaw * pRaw;
    mediump vec3 nLin = nRaw * nRaw;

    mediump vec3 d = normalize(c.sunDir_pad.xyz);
    mediump float wsum = abs(d.x) + abs(d.y) + abs(d.z) + 0.0001;
    mediump float direct = (
        max(0.0, d.x) * nLin.r + max(0.0, -d.x) * pLin.r +
        max(0.0, d.y) * nLin.g + max(0.0, -d.y) * pLin.g +
        max(0.0, d.z) * nLin.b + max(0.0, -d.z) * pLin.b
    ) / wsum;
    mediump float opp = (
        max(0.0, -d.x) * nLin.r + max(0.0, d.x) * pLin.r +
        max(0.0, -d.y) * nLin.g + max(0.0, d.y) * pLin.g +
        max(0.0, -d.z) * nLin.b + max(0.0, d.z) * pLin.b
    ) / wsum;

    mediump float trans = dot(pLin + nLin, vec3(1.0 / 6.0));
    mediump float facing = clamp((direct - opp * 0.62) / (direct + opp + 0.05), 0.0, 1.0);

    mediump float d16 = (direct * 1.55) / (1.0 + direct * 0.55);
    mediump float thickLit = clamp(
        mix(sqrt(d16), d16, 0.70) * 0.55 +
        mix(facing, facing * facing, 0.16) * 0.75,
        0.0, 1.0
    );
    mediump float filament = clamp((alpha - 0.02) / 0.28, 0.0, 1.0);
    mediump float dc = clamp(direct, 0.0, 1.0);
    mediump float thinLit = clamp(
        filament * 0.78 +
        mix(dc, dc * dc, 0.28) * 0.44,
        0.0, 1.0
    );
    mediump float litT = mix(thickLit, thinLit, clamp(c.tileScrollThinGlow.z, 0.0, 1.0));
    mediump float underWeight = clamp((-d.y - 0.15) * 1.15, 0.0, 0.88);
    mediump float underGrad = mix(1.0, smoothstep(0.06, 0.94, uv.y), underWeight);
    litT = clamp(litT * underGrad, 0.0, 1.0);

    mediump vec2 delta = (vScreenUv - c.sunScreen_pad.xy) * vec2(1.0, 1.65);
    mediump float dist2 = dot(delta, delta);
    mediump float prox = exp(-dist2 * 2.4) * c.tileScrollThinGlow.w;
    mediump float rimIn = clamp(litT * (0.42 + 0.85 * trans) + prox * (0.35 + 0.65 * trans), 0.0, 1.2);
    mediump float rimT = rimIn * sqrt(rimIn);

    mediump vec3 cShdRaw = max(c.ambient_bright.xyz, vec3(0.0));
    mediump vec3 cMidRaw = max(c.fillColor_glitch.xyz, vec3(0.0));
    mediump vec3 cSunRaw = max(c.sunColor_useLit.xyz, vec3(0.0));
    mediump vec3 cRimRaw = max(c.rimColor_pad.xyz, vec3(0.0));
    mediump vec3 cShd = cShdRaw * cShdRaw;
    mediump vec3 cMid = cMidRaw * cMidRaw;
    mediump vec3 cSun = cSunRaw * cSunRaw;
    mediump vec3 cRim = cRimRaw * cRimRaw;

    mediump float tr135 = clamp(trans * 1.35, 0.0, 1.0);
    mediump float midT = clamp(mix(sqrt(tr135), tr135, 0.56) * 0.58 + litT * 0.48, 0.0, 1.0);
    mediump vec3 body = mix(cShd, cMid, midT);

    mediump float litPos = max(litT, 0.0);
    mediump float sunW = clamp(mix(litPos, litPos * litPos, 0.30) * brightness + prox * 0.28, 0.0, 1.25);
    mediump vec3 linRgb = body * (1.0 - min(sunW, 1.0) * 0.62) + cSun * (sunW * 0.92) + cRim * (rimT * 0.34);

    mediump float maxC = max(linRgb.r, max(linRgb.g, linRgb.b));
    if (maxC > 0.72) {
        mediump float knee = 0.72 + (maxC - 0.72) / (1.0 + (maxC - 0.72) * 1.15);
        linRgb *= (knee / maxC);
    }
    mediump vec3 srgb = sqrt(clamp(linRgb, 0.0, 1.0));
    return srgb * c.tint.rgb;
}

void main() {
    CloudDrawData c = uClouds.clouds[vIdx];
    float uTileX = c.tileScrollThinGlow.x;
    float uScrollX = c.tileScrollThinGlow.y;
    float uGlitchMode = c.fillColor_glitch.w;
    float uTime = c.resTimeSeedTile.z;
    float uSeed = c.resTimeSeedTile.w;

    vec2 uv = uTileX > 1.05
        ? vec2(fract(vUv.x * uTileX - uScrollX), vUv.y)
        : vUv;

    if (uGlitchMode > 0.5) {
        float tq = floor(uTime * 9.0 + uSeed * 13.0);
        float slice = floor(uv.y * 14.0);
        float rn = hash12(vec2(slice + uSeed * 7.0, tq));
        if (rn > 0.72) {
            uv.x = fract(uv.x + (rn - 0.86) * 0.45);
        }
        float shift = 0.018 + 0.025 * step(0.82, rn);
        float aR, aG, aB;
        vec3 cR = evalCloud(c, vec2(fract(uv.x + shift), uv.y), aR);
        vec3 cG = evalCloud(c, uv, aG);
        vec3 cB = evalCloud(c, vec2(fract(uv.x - shift), uv.y), aB);
        float a = max(max(aR, aG), aB);
        if (a < 0.01) discard;
        vec3 col = vec3(cR.r * 1.15, cG.g * 1.1, cB.b * 1.25);
        float flick = hash12(vec2(uSeed * 3.1, floor(uTime * 15.0)));
        if (flick > 0.90) {
            col = vec3(1.0) - col * 0.6;
        }
        fragColor = vec4(clamp(col, 0.0, 1.0), a * c.tint.a);
        return;
    }

    float edge = uTileX > 1.05 ? smoothstep(0.0, 0.08, vUv.y) * smoothstep(1.0, 0.88, vUv.y) : 1.0;
    if (c.tint.a * edge < 0.004) discard;
    float a;
    vec3 col = evalCloud(c, uv, a);
    float finalAlpha = a * c.tint.a * edge;
    if (finalAlpha < 0.004) discard;
    fragColor = vec4(clamp(col, 0.0, 1.0), finalAlpha);
}
