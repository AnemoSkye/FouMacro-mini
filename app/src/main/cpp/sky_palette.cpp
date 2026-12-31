#include "sky_palette.h"

#include <cctype>
#include <cmath>

namespace fmvk {

void SkyPaletteEngine::clearTables() {
    tables_.clear();
}

void SkyPaletteEngine::addTable(const std::string& name, std::vector<PaletteStop> stops) {
    tables_[name] = std::move(stops);
}

std::string SkyPaletteEngine::normalizeKey(const std::string& s) {
    std::string out;
    out.reserve(s.size());
    size_t start = 0;
    while (start < s.size() && std::isspace(static_cast<unsigned char>(s[start]))) ++start;
    size_t end = s.size();
    while (end > start && std::isspace(static_cast<unsigned char>(s[end - 1]))) --end;

    bool prevSpace = false;
    for (size_t i = start; i < end; ++i) {
        unsigned char ch = static_cast<unsigned char>(s[i]);
        if (ch == ' ') {
            if (!prevSpace) {
                out.push_back(' ');
                prevSpace = true;
            }
        } else {
            prevSpace = false;
            if (ch < 128) {
                out.push_back(static_cast<char>(std::toupper(ch)));
            } else {
                out.push_back(static_cast<char>(ch));
            }
        }
    }
    return out;
}

float SkyPaletteEngine::smoothstep(float edge0, float edge1, float x) {
    float t = std::clamp((x - edge0) / (edge1 - edge0), 0.0f, 1.0f);
    return t * t * (3.0f - 2.0f * t);
}

void SkyPaletteEngine::hexToRgb(uint32_t c, float out[3]) {
    out[0] = ((c >> 16) & 0xFFu) / 255.0f;
    out[1] = ((c >> 8) & 0xFFu) / 255.0f;
    out[2] = (c & 0xFFu) / 255.0f;
}

void SkyPaletteEngine::setHex(PaletteResult& out, uint32_t topHex, uint32_t midHex, uint32_t botHex, float mp) {
    hexToRgb(topHex, out.top);
    hexToRgb(midHex, out.mid);
    hexToRgb(botHex, out.bot);
    out.midStop = mp;
}

void SkyPaletteEngine::evaluate(const std::string& biomeRaw, float elevationDeg, bool isPM, PaletteResult& out) const {
    const std::string b = normalizeKey(biomeRaw);
    const bool isNight = elevationDeg < -4.0f;

    if (b == "LOADING" || b == "TERMINATED") {
        setHex(out, 0x1A69D2, 0x3789E8, 0x6BB3F7);
    } else if (b == "HELL") {
        float nf = smoothstep(4.0f, -10.0f, elevationDeg);
        PaletteResult dayP, nightP;
        setHex(dayP, 0xC80800, 0xFF5500, 0xFFE53B);
        setHex(nightP, 0x8F0400, 0xE63900, 0xFFBE1A);
        lerpLab(dayP.top, nightP.top, nf, out.top);
        lerpLab(dayP.mid, nightP.mid, nf, out.mid);
        lerpLab(dayP.bot, nightP.bot, nf, out.bot);
        out.midStop = 0.5f;
    } else if (b == "STARFALL") {
        setHex(out, 0x06163D, 0x0F2D70, 0x1D4799);
    } else if (b == "CORRUPTION") {
        setHex(out, 0x7E22CE, 0x4C1D95, 0x160529);
    } else if (b == "NULL") {
        setHex(out, 0xF0F2F5, 0xB4BAC2, 0x6B717A);
    } else if (b == "HEAVEN") {
        setHex(out, 0xFFD363, 0xFFF0BA, 0xFFFFFF);
    } else if (b == "GLITCHED") {
        setHex(out, 0x000000, 0x000000, 0x000000);
    } else if (b == "AURORA") {
        setHex(out, 0x040B1A, 0x082438, 0x0D4252);
    } else if (b == "LOST FOREST") {
        setHex(out, 0x07241A, 0x144F37, 0x2E8B63);
    } else if (b == "DREAMSPACE") {
        setHex(out, 0xF472B6, 0xFBCFE8, 0xFFF8FC);
    } else if (b == "CYBERSPACE") {
        setHex(out, 0x1278E8, 0x073473, 0x020B1F);
    } else if (b == "THE RADIANT FOREST") {
        setHex(out, 0x4F6B1E, 0xC9CE48, 0xFFF7C2);
    } else if (b == "SINGULARITY") {
        setHex(out, 0x030205, 0x2B0D02, 0xEA580C, 0.56f);
    } else if (b == "GRAVEYARD") {
        setHex(out, 0x1A211A, 0x3A4537, 0x5E6B5A);
    } else if (b == "PUMPKIN MOON") {
        setHex(out, 0x210B04, 0x8F3306, 0xFF7A1A);
    } else if (b == "BLOOD RAIN") {
        setHex(out, 0x240207, 0x5C0611, 0x8B0A1A);
    } else if (b == "\xE3\x81\x86\xE3\x81\xA3\xE3\x81\x9B\xE3\x81\x87\xE3\x82\x8F") { // うっせぇわ
        setHex(out, 0x4A040C, 0xB50E20, 0xFF2336);
    } else if (b == "\xE5\x94\xB1") { // 唱
        setHex(out, 0x4D2800, 0xBD6B09, 0xFFB226);
    } else if (b == "\xE8\xB8\x8A") { // 踊
        setHex(out, 0x032F42, 0x0D82AD, 0x2DD5FF);
    } else if (b == "\xE3\x83\x93\xE3\x83\x90\xE3\x83\xAA\xE3\x82\xA6\xE3\x83\xA0") { // ビバリウム
        setHex(out, 0x1D3A4A, 0x5B9BB8, 0x99D2EB);
    } else if (b == "\xE3\x83\xA2\xE3\x83\xB3\xE3\x82\xB9\xE3\x83\x88\xE3\x83\xAD") { // モンストロ
        setHex(out, 0x36064A, 0x8D1BB8, 0xD742FF);
    } else if (b == "RAINY") {
        sampleTable("rain", elevationDeg, isPM, out);
    } else if (b == "SNOWY") {
        sampleTable("snow", elevationDeg, isPM, out);
    } else if (b == "SAND STORM" || b == "SANDSTORM") {
        sampleTable("dust", elevationDeg, isPM, out);
    } else {
        sampleDefaultSky(elevationDeg, isPM, out);
    }
}

void SkyPaletteEngine::sampleDefaultSky(float elevationDeg, bool isPM, PaletteResult& out) const {
    // Swap isPM so Sunset (PM) maps to rose-pink/mauve and Sunrise (AM) maps to warm golden stops.
    sampleTable("default_low", elevationDeg, !isPM, out);
    float twilightWeight = smoothstep(11.0f, 3.0f, elevationDeg) * smoothstep(-10.0f, -2.0f, elevationDeg);
    if (twilightWeight > 0.001f) {
        float t[3], m[3], b[3];
        if (!isPM) {
            float w = 0.42f * twilightWeight;
            hexToRgb(0x224982, t);
            hexToRgb(0x6285B5, m);
            hexToRgb(0xF2D58B, b);
            lerpLab(out.top, t, w, out.top);
            lerpLab(out.mid, m, w, out.mid);
            lerpLab(out.bot, b, w, out.bot);
        } else {
            float w = 0.38f * twilightWeight;
            hexToRgb(0x1E2F5C, t);
            hexToRgb(0x575282, m);
            hexToRgb(0xC67B88, b);
            lerpLab(out.top, t, w, out.top);
            lerpLab(out.mid, m, w, out.mid);
            lerpLab(out.bot, b, w, out.bot);
        }
    }
}

void SkyPaletteEngine::sampleTable(const std::string& tableName, float elevationDeg, bool isPM, PaletteResult& out) const {
    auto it = tables_.find(tableName);
    if (it == tables_.end() || it->second.empty()) {
        setHex(out, 0x064B8E, 0x3679BA, 0x62A3E5);
        return;
    }
    const auto& stops = it->second;
    float query = std::clamp(isPM ? (180.0f - elevationDeg) : elevationDeg, -90.0f, 270.0f);
    const PaletteStop* s0 = &stops.front();
    const PaletteStop* s1 = &stops.back();

    for (size_t i = 0; i + 1 < stops.size(); ++i) {
        const auto& a = stops[i];
        const auto& b = stops[i + 1];
        if (query >= a.unwrapped() && query <= b.unwrapped()) {
            s0 = &a;
            s1 = &b;
            break;
        }
    }
    float span = s1->unwrapped() - s0->unwrapped();
    float u = (std::fabs(span) < 0.0001f) ? 0.0f : std::clamp((query - s0->unwrapped()) / span, 0.0f, 1.0f);
    lerpLab(s0->top, s1->top, u, out.top);
    lerpLab(s0->mid, s1->mid, u, out.mid);
    lerpLab(s0->bot, s1->bot, u, out.bot);
    out.midStop = s0->midStop + (s1->midStop - s0->midStop) * u;
}

float SkyPaletteEngine::srgbToLinear(float c) {
    return (c <= 0.04045f) ? (c / 12.92f) : std::pow((c + 0.055f) / 1.055f, 2.4f);
}

float SkyPaletteEngine::linearToSrgb(float c) {
    float v = std::clamp(c, 0.0f, 1.0f);
    return (v <= 0.0031308f) ? (v * 12.92f) : (1.055f * std::pow(v, 1.0f / 2.4f) - 0.055f);
}

float SkyPaletteEngine::pivotXyz(float v) {
    return (v > 0.008856f) ? std::pow(v, 1.0f / 3.0f) : (7.787f * v + 16.0f / 116.0f);
}

float SkyPaletteEngine::invPivotXyz(float v) {
    float v3 = v * v * v;
    return (v3 > 0.008856f) ? v3 : ((v - 16.0f / 116.0f) / 7.787f);
}

void SkyPaletteEngine::srgbToLab(const float rgb[3], float out[3]) {
    float r = srgbToLinear(rgb[0]);
    float g = srgbToLinear(rgb[1]);
    float b = srgbToLinear(rgb[2]);
    float x = (r * 0.4124564f + g * 0.3575761f + b * 0.1804375f) / 0.95047f;
    float y = (r * 0.2126729f + g * 0.7151522f + b * 0.0721750f);
    float z = (r * 0.0193339f + g * 0.1191920f + b * 0.9503041f) / 1.08883f;
    float fx = pivotXyz(x);
    float fy = pivotXyz(y);
    float fz = pivotXyz(z);
    out[0] = 116.0f * fy - 16.0f;
    out[1] = 500.0f * (fx - fy);
    out[2] = 200.0f * (fy - fz);
}

void SkyPaletteEngine::labToSrgb(float l, float a, float b, float out[3]) {
    float fy = (l + 16.0f) / 116.0f;
    float fx = a / 500.0f + fy;
    float fz = fy - b / 200.0f;
    float x = invPivotXyz(fx) * 0.95047f;
    float y = invPivotXyz(fy);
    float z = invPivotXyz(fz) * 1.08883f;
    float r = x * 3.2404542f - y * 1.5371385f - z * 0.4985314f;
    float g = -x * 0.9692660f + y * 1.8760108f + z * 0.0415560f;
    float bl = x * 0.0556434f - y * 0.2040259f + z * 1.0572252f;
    out[0] = linearToSrgb(r);
    out[1] = linearToSrgb(g);
    out[2] = linearToSrgb(bl);
}

void SkyPaletteEngine::lerpLab(const float c0[3], const float c1[3], float t, float out[3]) {
    float lab0[3], lab1[3];
    srgbToLab(c0, lab0);
    srgbToLab(c1, lab1);
    float l = lab0[0] + (lab1[0] - lab0[0]) * t;
    float a = lab0[1] + (lab1[1] - lab0[1]) * t;
    float b = lab0[2] + (lab1[2] - lab0[2]) * t;
    labToSrgb(l, a, b, out);
}

void SkyPaletteEngine::lerpPaletteLab(const PaletteResult& a, const PaletteResult& b, float t, PaletteResult& out) {
    float k = std::clamp(t, 0.0f, 1.0f);
    lerpLab(a.top, b.top, k, out.top);
    lerpLab(a.mid, b.mid, k, out.mid);
    lerpLab(a.bot, b.bot, k, out.bot);
    out.midStop = a.midStop + (b.midStop - a.midStop) * k;
}

} // namespace fmvk
