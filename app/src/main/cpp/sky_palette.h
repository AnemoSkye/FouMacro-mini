#pragma once

#include <string>
#include <unordered_map>
#include <vector>
#include <algorithm>

namespace fmvk {

struct PaletteStop {
    float elevation = 0.0f;
    bool isPM = false;
    float top[3] = {0.0f, 0.0f, 0.0f};
    float mid[3] = {0.0f, 0.0f, 0.0f};
    float bot[3] = {0.0f, 0.0f, 0.0f};
    float midStop = 0.5f;

    float unwrapped() const {
        return isPM ? (180.0f - elevation) : elevation;
    }
};

struct PaletteResult {
    float top[3] = {0.0f, 0.0f, 0.0f};
    float mid[3] = {0.0f, 0.0f, 0.0f};
    float bot[3] = {0.0f, 0.0f, 0.0f};
    float midStop = 0.5f;

    void copyFrom(const PaletteResult& o) {
        for (int i = 0; i < 3; ++i) {
            top[i] = o.top[i];
            mid[i] = o.mid[i];
            bot[i] = o.bot[i];
        }
        midStop = o.midStop;
    }

    void lerpToward(const PaletteResult& target, float t) {
        float k = std::clamp(t, 0.0f, 1.0f);
        for (int i = 0; i < 3; ++i) {
            top[i] += (target.top[i] - top[i]) * k;
            mid[i] += (target.mid[i] - mid[i]) * k;
            bot[i] += (target.bot[i] - bot[i]) * k;
        }
        midStop += (target.midStop - midStop) * k;
    }
};

class SkyPaletteEngine {
public:
    void clearTables();
    void addTable(const std::string& name, std::vector<PaletteStop> stops);
    void evaluate(const std::string& biomeRaw, float elevationDeg, bool isPM, PaletteResult& out) const;

    static void lerpPaletteLab(const PaletteResult& a, const PaletteResult& b, float t, PaletteResult& out);
    static std::string normalizeKey(const std::string& s);

private:
    std::unordered_map<std::string, std::vector<PaletteStop>> tables_;

    void sampleDefaultSky(float elevationDeg, bool isPM, PaletteResult& out) const;
    void sampleTable(const std::string& tableName, float elevationDeg, bool isPM, PaletteResult& out) const;
    static void setHex(PaletteResult& out, uint32_t topHex, uint32_t midHex, uint32_t botHex, float mp = 0.5f);
    static void hexToRgb(uint32_t c, float out[3]);
    static void lerpLab(const float c0[3], const float c1[3], float t, float out[3]);
    static float srgbToLinear(float c);
    static float linearToSrgb(float c);
    static float pivotXyz(float v);
    static float invPivotXyz(float v);
    static void srgbToLab(const float rgb[3], float out[3]);
    static void labToSrgb(float l, float a, float b, float out[3]);
    static float smoothstep(float edge0, float edge1, float x);
};

} // namespace fmvk
