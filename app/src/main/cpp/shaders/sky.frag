#version 450

layout(location = 0) in vec2 vUv;
layout(location = 0) out vec4 fragColor;

layout(push_constant) uniform SkyPC {
    vec4 topColor_midStop; // rgb = topColor, a = midStop
    vec4 midColor_time;    // rgb = midColor, a = time
    vec4 botColor_fxInt;   // rgb = botColor, a = fxIntensity (0..1)
    vec4 fxParams;         // x = fxMode (0..7), y = aspect (w/h), z = 0, w = 0
} pc;

float hash12(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

float hash11(float p) {
    p = fract(p * 0.1031);
    p *= p + 33.33;
    p *= p + p;
    return fract(p);
}

float noise2(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    float a = hash12(i);
    float b = hash12(i + vec2(1.0, 0.0));
    float c = hash12(i + vec2(0.0, 1.0));
    float d = hash12(i + vec2(1.0, 1.0));
    return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
}

// Clean crisp SDF glyph for binary '0' and '1'
float digit01(vec2 cellUv, float isOne) {
    vec2 p = cellUv - vec2(0.5);
    p.x *= 1.15;
    if (isOne > 0.5) {
        // Vertical stem + top serif + bottom foot
        float stem = smoothstep(0.11, 0.05, abs(p.x - 0.01)) * smoothstep(0.39, 0.32, abs(p.y));
        float foot = smoothstep(0.07, 0.02, abs(p.y - 0.33)) * smoothstep(0.24, 0.17, abs(p.x));
        vec2 sd = p - vec2(-0.08, -0.25);
        float serif = smoothstep(0.06, 0.02, abs(sd.y + sd.x * 0.72)) * smoothstep(0.12, 0.05, abs(sd.x));
        return clamp(max(max(stem, foot), serif), 0.0, 1.0);
    } else {
        // Rounded hollow digital zero
        vec2 q = p / vec2(0.25, 0.34);
        float d = abs(length(q) - 0.80);
        return smoothstep(0.32, 0.12, d);
    }
}

vec3 evalBinaryLayer(vec2 uv, float cols, float rows, float speedScale, float seed, float uTime, float brightness) {
    vec2 grid = vec2(uv.x * cols, uv.y * rows);
    vec2 cell = floor(grid);
    vec2 local = fract(grid);

    float colId = cell.x + seed * 37.0;
    float rnd = hash11(colId * 1.37);
    float rnd2 = hash11(colId * 4.19 + 9.2);
    float speed = (1.6 + rnd * 3.0) * speedScale;
    float streakLen = 5.0 + rnd2 * 11.0;

    float headY = mod(uTime * speed + rnd * 50.0, rows + streakLen * 1.4) - streakLen * 0.3;
    float distBehind = headY - cell.y;
    if (distBehind < 0.0 || distBehind > streakLen) return vec3(0.0);

    float tail = pow(clamp(1.0 - distBehind / streakLen, 0.0, 1.0), 1.65);
    float isHead = smoothstep(1.1, 0.0, distBehind);

    float bitRate = isHead > 0.3 ? 10.0 : (1.5 + rnd * 3.0);
    float bit = step(0.5, hash12(vec2(colId, cell.y + floor(uTime * bitRate) * 0.73)));
    float glyph = digit01(local, bit);

    // Subtle column presence variation
    float colMask = 0.42 + 0.58 * rnd2;
    vec3 bodyCol = mix(vec3(0.06, 0.28, 0.92), vec3(0.20, 0.78, 1.00), tail);
    vec3 headCol = vec3(0.84, 0.98, 1.00);
    vec3 c = mix(bodyCol, headCol, isHead * 0.85);
    float glow = (tail * 0.82 + isHead * 0.95) * colMask * brightness;
    return c * glyph * glow;
}

vec3 evalAuroraCurtain(float x, float yTop, float uTime, float baseY, float heightScale, float freq, float phase, float speed, vec3 botCol, vec3 midCol, vec3 topCol) {
    float wave = sin(x * freq + uTime * speed + phase) * 0.065
               + sin(x * freq * 1.9 - uTime * speed * 0.72 + phase * 1.7) * 0.032
               + (noise2(vec2(x * 3.2 + uTime * speed * 0.45, phase * 3.0)) - 0.5) * 0.055;
    float yBot = baseY + wave;
    float h = yBot - yTop; // positive above the glowing lower edge
    if (h < -0.02 || h > heightScale * 1.25) return vec3(0.0);

    float vn = clamp(h / max(heightScale, 0.01), 0.0, 1.0);
    // Crisp lower ribbon edge fading smoothly upward into wispy rays
    float vertMask = smoothstep(-0.015, 0.038, h) * pow(1.0 - vn, 1.85);

    // Fine magnetic-field vertical striations drifting sideways
    float rays = 0.52 + 0.48 * sin(x * 36.0 + wave * 28.0 - uTime * speed * 1.8 + phase * 4.0);
    float raysFine = 0.62 + 0.38 * noise2(vec2(x * 22.0 + uTime * speed * 0.7, vn * 1.6 + phase));
    float shimmer = rays * raysFine;

    vec3 gradCol = vn < 0.38
        ? mix(botCol, midCol, vn / 0.38)
        : mix(midCol, topCol, (vn - 0.38) / 0.62);
    return gradCol * vertMask * shimmer;
}

void main() {
    // Vulkan UV origin is top-left: yTop = 0 at top, 1 at bottom.
    float yTop = clamp(vUv.y, 0.0, 1.0);
    float m = clamp(pc.topColor_midStop.a, 0.05, 0.95);
    vec3 topColor = pc.topColor_midStop.rgb;
    vec3 midColor = pc.midColor_time.rgb;
    vec3 botColor = pc.botColor_fxInt.rgb;
    float uTime = pc.midColor_time.a;
    float uFx = clamp(pc.botColor_fxInt.a, 0.0, 1.0);
    int mode = int(pc.fxParams.x + 0.5);
    float aspect = max(pc.fxParams.y, 0.25);

    vec3 col;
    if (yTop <= m) {
        col = mix(topColor, midColor, yTop / m);
    } else {
        col = mix(midColor, botColor, (yTop - m) / (1.0 - m));
    }

    if (uFx > 0.005) {
        if (mode == 1) {
            // GLITCHED: scanlines, chromatic bars & glitch blocks
            float uvY = 1.0 - yTop;
            float tSlice = floor(uTime * 11.0);
            float band = floor(uvY * 42.0);
            float r = hash12(vec2(band, tSlice));
            float scan = 0.025 * sin(uvY * 900.0 + uTime * 30.0);
            col += vec3(0.0, scan * 0.8, scan) * uFx;
            if (r > 0.968) {
                float hueSel = hash12(vec2(band * 3.1, tSlice + 7.0));
                vec3 barCol = hueSel < 0.35 ? vec3(0.18, 0.95, 0.52)
                            : hueSel < 0.70 ? vec3(0.05, 0.85, 1.0)
                            : vec3(1.0, 0.15, 0.55);
                float mask = step(0.12, fract(vUv.x * 3.0 + r * 17.0));
                col = mix(col, barCol * 0.55, mask * uFx * 0.85);
            }
            vec2 block = floor(vec2(vUv.x, uvY) * vec2(26.0, 54.0));
            float br = hash12(block + floor(uTime * 14.0));
            if (br > 0.992) {
                col += vec3(0.25, 0.95, 0.65) * 0.32 * uFx;
            }
        } else if (mode == 2) {
            // AURORA: 3 layered polar silk curtains with vertical magnetic striations
            vec3 a1 = evalAuroraCurtain(vUv.x, yTop, uTime, 0.42, 0.34, 4.2, 0.4, 0.38,
                                        vec3(0.17, 1.00, 0.61), vec3(0.13, 0.89, 1.00), vec3(0.68, 0.32, 1.00));
            vec3 a2 = evalAuroraCurtain(vUv.x, yTop, uTime, 0.31, 0.28, 5.8, 2.3, -0.30,
                                        vec3(0.10, 0.94, 0.76), vec3(0.24, 0.72, 1.00), vec3(0.78, 0.36, 1.00));
            vec3 a3 = evalAuroraCurtain(vUv.x, yTop, uTime, 0.54, 0.25, 3.1, 4.7, 0.24,
                                        vec3(0.22, 1.00, 0.54), vec3(0.08, 0.82, 0.92), vec3(0.45, 0.30, 0.92));
            vec3 aurora = a1 * 0.92 + a2 * 0.68 + a3 * 0.52;
            // Subtle polar atmospheric glow near upper sky
            float glowBand = exp(-pow((yTop - 0.34) * 3.6, 2.0)) * 0.16;
            col += (aurora + vec3(0.06, 0.42, 0.48) * glowBand) * uFx;
        } else if (mode == 3) {
            // CYBERSPACE: 2-layer parallax raining binary (0 / 1) on blue -> dark blue gradient
            vec3 binBack = evalBinaryLayer(vUv, 24.0, 48.0, 0.65, 1.0, uTime, 0.36);
            vec3 binFront = evalBinaryLayer(vUv, 15.0, 30.0, 1.05, 5.0, uTime, 0.92);
            // Subtle cyber perspective grid whisper near the bottom horizon
            float horizFade = smoothstep(0.68, 1.0, yTop);
            float gy = fract((yTop - 0.68) * 14.0 - uTime * 0.45);
            float gx = fract((vUv.x - 0.5) * (12.0 / max(0.32, yTop - 0.56)) + 0.5);
            float gridLine = (smoothstep(0.05, 0.0, min(gy, 1.0 - gy)) +
                              smoothstep(0.04, 0.0, min(gx, 1.0 - gx))) * 0.10 * horizFade;
            col += (binBack + binFront + vec3(0.22, 0.68, 1.0) * gridLine) * uFx;
        } else if (mode == 4) {
            // SINGULARITY: Large centered relativistic black hole with accretion disk & Einstein rings
            vec2 p = vUv - vec2(0.50, 0.47);
            p.x *= aspect;
            float r = length(p);
            float r0 = 0.145; // Event horizon radius

            // Slight dramatic tilt (-14 deg)
            float ca = 0.9703;
            float sa = -0.2419;
            vec2 pt = vec2(p.x * ca - p.y * sa, p.x * sa + p.y * ca);

            // Outer warm gravitational corona
            float corona = exp(-max(0.0, r - r0) * 5.2) * 0.62;
            vec3 coronaCol = mix(vec3(1.0, 0.48, 0.10), vec3(0.55, 0.12, 0.02), clamp((r - r0) * 2.4, 0.0, 1.0));

            // Turbulent tilted accretion disk (wide horizontal ellipse)
            float diskR = length(vec2(pt.x, pt.y * 5.2));
            float ang = atan(pt.y * 5.2, pt.x);
            float swirl = sin(ang * 3.0 - uTime * 1.65 + diskR * 18.0) * 0.5 + 0.5;
            float filaments = noise2(vec2(diskR * 16.0 - uTime * 0.55, ang * 2.4 + uTime * 0.9));
            float diskBand = smoothstep(r0 * 0.90, r0 * 1.28, diskR) * smoothstep(0.46, r0 * 1.38, diskR);
            float doppler = 0.68 + 0.52 * clamp(-pt.x / max(diskR, 0.05), -1.0, 1.0); // Relativistic beaming
            float diskLum = diskBand * (0.55 + 0.45 * swirl) * (0.65 + 0.65 * filaments) * doppler;
            vec3 diskCol = mix(vec3(0.92, 0.24, 0.03), vec3(1.0, 0.86, 0.50), clamp(diskLum * 1.15, 0.0, 1.0));

            // Gravitationally lensed upper & lower Einstein arches curving around the event horizon
            float archR = length(vec2(pt.x * 0.96, pt.y * 1.06));
            float archBand = exp(-pow((archR - (r0 + 0.020)) * 22.0, 2.0));
            float archPolar = smoothstep(0.08, 0.55, abs(pt.y) / max(archR, 0.001));
            float archNoise = 0.72 + 0.28 * noise2(vec2(ang * 3.0 + uTime * 0.7, archR * 25.0));
            float archLum = archBand * archPolar * archNoise * (0.75 + 0.35 * doppler);
            vec3 archCol = mix(vec3(1.0, 0.42, 0.06), vec3(1.0, 0.92, 0.68), clamp(archLum, 0.0, 1.0));

            // Blazing thin photon ring hugs the event horizon
            float photon = exp(-pow((r - r0) * 68.0, 2.0)) * (0.95 + 0.45 * doppler);
            vec3 photonCol = vec3(1.0, 0.92, 0.66) * photon * 1.25;

            // Back half of disk + arches + corona behind sphere
            vec3 bhGlow = coronaCol * corona + archCol * archLum * 1.15 + diskCol * diskLum * 0.95;
            vec3 holeCol = mix(col + bhGlow * uFx, vec3(0.01, 0.005, 0.015), smoothstep(r0 + 0.012, r0 - 0.005, r) * uFx);

            // Front half of the accretion disk crossing in front of the black hole shadow
            float frontMask = smoothstep(-0.008, 0.026, pt.y) * smoothstep(r0 + 0.06, r0 * 0.75, abs(pt.y * 1.0));
            float frontGlow = diskLum * frontMask * 1.35;
            col = holeCol + (diskCol * frontGlow + photonCol) * uFx;
        } else if (mode == 5) {
            // LOST FOREST: Volumetric emerald-gold canopy god-rays & mystical haze
            vec2 rayOrigin = vec2(0.18, -0.18);
            vec2 d = vUv - rayOrigin;
            float rayAng = atan(d.y * 1.2, d.x);
            float rays = pow(max(0.0, sin(rayAng * 10.0 + uTime * 0.16) * 0.5 + 0.5), 3.0) * 0.65
                       + pow(max(0.0, sin(rayAng * 17.0 - uTime * 0.11 + 1.4) * 0.5 + 0.5), 4.0) * 0.35;
            float reach = smoothstep(0.95, 0.05, length(d * vec2(0.85, 1.0)));
            float mist = smoothstep(0.45, 1.0, yTop) * (0.14 + 0.06 * noise2(vec2(vUv.x * 4.0 + uTime * 0.08, yTop * 3.0)));
            col += (vec3(0.46, 0.96, 0.58) * rays * reach * 0.24 + vec3(0.18, 0.56, 0.38) * mist) * uFx;
        } else if (mode == 6) {
            // THE RADIANT FOREST: Radial cathedral golden sunbeams & luminous haze
            vec2 sunPos = vec2(0.50, -0.10);
            vec2 d = vUv - sunPos;
            float rayAng = atan(d.y * 1.35, d.x);
            float beams = pow(max(0.0, sin(rayAng * 12.0 + uTime * 0.14) * 0.5 + 0.5), 2.8) * 0.65
                        + pow(max(0.0, sin(rayAng * 21.0 - uTime * 0.09 + 2.1) * 0.5 + 0.5), 4.0) * 0.35;
            float falloff = smoothstep(1.10, 0.0, length(d * vec2(0.8, 1.05)));
            float canopyBloom = exp(-length(d * vec2(1.4, 2.2)) * 2.4) * 0.30;
            col += (vec3(1.00, 0.96, 0.64) * beams * falloff * 0.28 + vec3(1.00, 0.97, 0.78) * canopyBloom) * uFx;
        } else if (mode == 7) {
            // DREAMSPACE: Soft pastel pink-to-pearl silk aura waves & subtle sparkle shimmer
            float w1 = sin(vUv.x * 4.5 + yTop * 3.2 + uTime * 0.38) * 0.5 + 0.5;
            float w2 = sin(vUv.x * 3.0 - yTop * 4.6 - uTime * 0.29 + 1.8) * 0.5 + 0.5;
            float silk = pow(w1 * w2, 1.6) * smoothstep(0.95, 0.12, yTop);
            float halo = exp(-pow((yTop - 0.52) * 2.8, 2.0)) * 0.10;
            col += (vec3(1.00, 0.94, 0.98) * silk * 0.16 + vec3(0.98, 0.80, 0.92) * halo) * uFx;
        }
    }

    float dither = (hash12(gl_FragCoord.xy + fract(uTime)) - 0.5) * (1.0 / 255.0);
    fragColor = vec4(clamp(col + dither, 0.0, 1.0), 1.0);
}
