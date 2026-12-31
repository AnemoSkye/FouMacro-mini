#pragma once

#include <cstdint>
#include <cmath>
#include <cstring>
#include <chrono>
#include <mutex>
#include <string>
#include <vector>
#include <algorithm>

namespace fmvk {

static constexpr uint32_t MAX_FRAMES_IN_FLIGHT = 2;
static constexpr uint32_t MAX_CLOUDS = 64;
static constexpr uint32_t MAX_SPRITES = 1024;
static constexpr uint32_t MAX_GLASS_SURFACES = 32;
static constexpr uint32_t MAX_COLLIDERS = 8;
static constexpr uint32_t MAX_TEXT_LAYERS = 2; // 0 = Hero Clock, 1 = Top Subtitle

static constexpr uint32_t GLASS_FLAG_COLLIDES_RAIN = 1u << 0;

struct alignas(16) Vec4 {
    float x = 0.0f;
    float y = 0.0f;
    float z = 0.0f;
    float w = 0.0f;
};
static_assert(sizeof(Vec4) == 16);

struct alignas(16) SkyPushConstants {
    Vec4 topColor_midStop;
    Vec4 midColor_time;
    Vec4 botColor_glitch; // w = fxIntensity (0..1)
    Vec4 fxParams;        // x = fxMode (0..7), y = aspect (w/h), z = 0, w = 0
};
static_assert(sizeof(SkyPushConstants) == 64);

struct alignas(16) CloudDrawData {
    Vec4 centerSize;         // cx, cy, w, h
    Vec4 resTimeSeedTile;    // resW, resH, time, seed
    Vec4 tileScrollThinGlow; // tileX, scrollX, thinCloud, sunScreenGlow
    Vec4 ambient_bright;     // ambR, ambG, ambB, brightness
    Vec4 sunColor_useLit;    // sunR, sunG, sunB, useLighting
    Vec4 fillColor_glitch;   // fillR, fillG, fillB, glitchMode
    Vec4 rimColor_pad;       // rimR, rimG, rimB, 0
    Vec4 sunDir_pad;         // dirX, dirY, dirZ, 0
    Vec4 tint;               // r, g, b, a
    Vec4 sunScreen_pad;      // scrX, scrY, 0, 0
};
static_assert(sizeof(CloudDrawData) == 160);

struct alignas(16) MoonPushConstants {
    Vec4 centerSize;       // cx, cy, w, h
    Vec4 res_rot_brighten; // resW, resH, rot, brightenDarks
    Vec4 tint;             // r, g, b, a
};
static_assert(sizeof(MoonPushConstants) == 48);

struct alignas(16) SpriteInstance {
    Vec4 centerSize; // cx, cy, w, h
    Vec4 uvRect;     // u0, v0, uw, vh
    Vec4 tint;       // r, g, b, a
    Vec4 params;     // rot, premultiply, useLumaAsAlpha, alphaBoost
};
static_assert(sizeof(SpriteInstance) == 64);

struct SpritePushConstants {
    float resW;
    float resH;
    uint32_t baseInstance;
    uint32_t pad;
};
static_assert(sizeof(SpritePushConstants) == 16);

struct BlurPushConstants {
    float invDstW;
    float invDstH;
    float dirX;
    float dirY;
    float stepScale;
    int32_t dstW;
    int32_t dstH;
    float pad;
};
static_assert(sizeof(BlurPushConstants) == 32);

struct alignas(16) CompositePushConstants {
    Vec4 edgeTop;  // heightNorm, intensity, 0, 0
    Vec4 edgeBot;  // heightNorm, intensity, 0, 0
    Vec4 edgeTint; // r, g, b, a
};
static_assert(sizeof(CompositePushConstants) == 48);

struct alignas(16) DepthScrimPushConstants {
    Vec4 params; // x=depthBlurFactor, y=dimAlpha, z=0, w=0
};
static_assert(sizeof(DepthScrimPushConstants) == 16);

struct alignas(16) ClockPushConstants {
    Vec4 rect;        // x, y, w, h
    Vec4 res_lum_str; // resW, resH, clockLum, overlayStrength
    Vec4 tint;        // r, g, b, opacity
    Vec4 flags;       // x=glassRim, y=isDarkInk, z=refractionStrength, w=shadowStrength
};
static_assert(sizeof(ClockPushConstants) == 64);

struct alignas(16) GlassSurface {
    Vec4 rect;         // x, y, w, h (pixels)
    Vec4 rect2;        // x2, y2, w2, h2 (optional second pill for SDF smooth union)
    Vec4 clipRect;     // left, top, right, bottom (pixels)
    Vec4 tint;         // r, g, b, a (pill 1)
    Vec4 borderColor;  // r, g, b, a (pill 1)
    Vec4 tint2;        // r, g, b, a (pill 2, negative a = inherit pill 1)
    Vec4 borderColor2; // r, g, b, a (pill 2, negative a = inherit pill 1)
    Vec4 style;        // cornerRadiusPx, overlayAlpha, refractionStrength, specularStrength
    Vec4 morphParams;  // smoothK, cornerRadius2Px, opacity, chromaticAberration
    Vec4 extra;        // blurMix, shadowStrength, flags, zLayer
};
static_assert(sizeof(GlassSurface) == 160);

static constexpr size_t GLASS_FLOATS_PER_SURFACE = 40;

struct GlassPushConstants {
    float resW;
    float resH;
    uint32_t baseIndex;
    uint32_t pad;
};
static_assert(sizeof(GlassPushConstants) == 16);

struct TextLayerState {
    float x = 0.0f;
    float y = 0.0f;
    float w = 0.0f;
    float h = 0.0f;
    float r = 0.94f;
    float g = 0.96f;
    float b = 1.0f;
    float opacity = 1.0f;
    float overlayStrength = 0.88f;
    bool glassRim = true;
    bool isDarkInk = false;
    float refractionStrength = 1.0f;
    float shadowStrength = 0.18f;
    bool visible = false;
};

struct PendingMaskUpload {
    std::vector<uint8_t> rgba;
    uint32_t width = 0;
    uint32_t height = 0;
    bool dirty = false;
};

struct CardCollider {
    float left = 0.0f;
    float top = 0.0f;
    float right = 0.0f;
    float bottom = 0.0f;
};

struct FrameStats {
    float fps = 0.0f;
    float frameMs = 0.0f;
    uint32_t drawCalls = 0;
    float avgLum = 0.45f;
    float clockLum = 0.45f;
};

struct WeatherSnapshot {
    std::string biome = "NORMAL";
    std::string gameTime = "Daytime";
    std::string cloudRegime = "CIRRUS";
    float solarElevationOverride = NAN;
    bool paused = false;
    bool effectsEnabled = true;
    float depthBlur = 0.0f;
    float edgeTopHeight = 0.14f;
    float edgeTopIntensity = 0.85f;
    float edgeBotHeight = 0.18f;
    float edgeBotIntensity = 0.85f;
    float edgeTintR = 0.04f;
    float edgeTintG = 0.07f;
    float edgeTintB = 0.13f;
    float edgeTintA = 0.28f;
};

class SharedEngineState {
public:
    void setWeather(const std::string& biome,
                    const std::string& gameTime,
                    float solarElevOverride,
                    const std::string& cloudRegime) {
        std::lock_guard<std::mutex> lk(mu_);
        weather_.biome = biome;
        weather_.gameTime = gameTime;
        weather_.solarElevationOverride = solarElevOverride;
        weather_.cloudRegime = cloudRegime;
        markUiActiveLocked();
    }

    void setPaused(bool paused) {
        std::lock_guard<std::mutex> lk(mu_);
        weather_.paused = paused;
        markUiActiveLocked();
    }

    void setEffectsEnabled(bool enabled) {
        std::lock_guard<std::mutex> lk(mu_);
        weather_.effectsEnabled = enabled;
        markUiActiveLocked();
    }

    bool isEffectsEnabled() const {
        std::lock_guard<std::mutex> lk(mu_);
        return weather_.effectsEnabled;
    }

    bool isIdleLowPower() const {
        std::lock_guard<std::mutex> lk(mu_);
        if (weather_.effectsEnabled || uiDirty_) return false;
        auto elapsed = std::chrono::steady_clock::now() - lastUiActive_;
        return elapsed > std::chrono::milliseconds(450);
    }

    void setDepthBlur(float amount) {
        std::lock_guard<std::mutex> lk(mu_);
        float clamped = std::clamp(amount, 0.0f, 1.0f);
        if (std::fabs(weather_.depthBlur - clamped) > 0.001f) {
            weather_.depthBlur = clamped;
            markUiActiveLocked();
        }
    }

    void setEdgeBlur(float topH, float topInt, float botH, float botInt,
                     float tr, float tg, float tb, float ta) {
        std::lock_guard<std::mutex> lk(mu_);
        weather_.edgeTopHeight = std::clamp(topH, 0.0f, 0.5f);
        weather_.edgeTopIntensity = std::clamp(topInt, 0.0f, 1.0f);
        weather_.edgeBotHeight = std::clamp(botH, 0.0f, 0.5f);
        weather_.edgeBotIntensity = std::clamp(botInt, 0.0f, 1.0f);
        weather_.edgeTintR = tr;
        weather_.edgeTintG = tg;
        weather_.edgeTintB = tb;
        weather_.edgeTintA = ta;
        markUiActiveLocked();
    }

    bool setGlassSurfaces(const GlassSurface* ptr, size_t count) {
        std::lock_guard<std::mutex> lk(mu_);
        size_t n = std::min<size_t>(count, MAX_GLASS_SURFACES);
        if (n == glassSurfaces_.size() &&
            (n == 0 || std::memcmp(ptr, glassSurfaces_.data(), n * sizeof(GlassSurface)) == 0)) {
            return false;
        }
        glassSurfaces_.assign(ptr, ptr + n);
        markUiActiveLocked();
        return true;
    }

    void setTextLayerParams(uint32_t slot, const TextLayerState& state) {
        if (slot >= MAX_TEXT_LAYERS) return;
        std::lock_guard<std::mutex> lk(mu_);
        textLayers_[slot] = state;
        markUiActiveLocked();
    }

    void queueTextMaskUpload(uint32_t slot, std::vector<uint8_t> rgba, uint32_t width, uint32_t height) {
        if (slot >= MAX_TEXT_LAYERS || width == 0 || height == 0 || rgba.empty()) return;
        std::lock_guard<std::mutex> lk(mu_);
        pendingMasks_[slot].rgba = std::move(rgba);
        pendingMasks_[slot].width = width;
        pendingMasks_[slot].height = height;
        pendingMasks_[slot].dirty = true;
        markUiActiveLocked();
    }

    void snapshot(WeatherSnapshot& outWeather,
                  std::vector<GlassSurface>& outGlass,
                  TextLayerState outText[MAX_TEXT_LAYERS]) {
        std::lock_guard<std::mutex> lk(mu_);
        outWeather = weather_;
        outGlass = glassSurfaces_;
        for (uint32_t i = 0; i < MAX_TEXT_LAYERS; ++i) {
            outText[i] = textLayers_[i];
        }
        uiDirty_ = false;
    }

    bool takePendingMask(uint32_t slot, PendingMaskUpload& out) {
        if (slot >= MAX_TEXT_LAYERS) return false;
        std::lock_guard<std::mutex> lk(mu_);
        if (!pendingMasks_[slot].dirty) return false;
        out = std::move(pendingMasks_[slot]);
        pendingMasks_[slot] = PendingMaskUpload{};
        return true;
    }

    void setStats(const FrameStats& s) {
        std::lock_guard<std::mutex> lk(mu_);
        stats_ = s;
    }

    FrameStats getStats() const {
        std::lock_guard<std::mutex> lk(mu_);
        return stats_;
    }

private:
    void markUiActiveLocked() {
        uiDirty_ = true;
        lastUiActive_ = std::chrono::steady_clock::now();
    }

    mutable std::mutex mu_;
    WeatherSnapshot weather_;
    std::vector<GlassSurface> glassSurfaces_;
    TextLayerState textLayers_[MAX_TEXT_LAYERS];
    PendingMaskUpload pendingMasks_[MAX_TEXT_LAYERS];
    FrameStats stats_;
    bool uiDirty_ = true;
    std::chrono::steady_clock::time_point lastUiActive_ = std::chrono::steady_clock::now();
};

} // namespace fmvk
