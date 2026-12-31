#pragma once

#include "sky_palette.h"
#include "vk_context.h"
#include "weather_types.h"

#include <functional>
#include <random>
#include <string>
#include <vector>

namespace fmvk {

struct DecodedImage {
    std::vector<uint8_t> rgba;
    uint32_t width = 0;
    uint32_t height = 0;
};

using AssetDecodeFn = std::function<bool(const std::string& assetPath, DecodedImage& out)>;

class WeatherRenderer {
public:
    WeatherRenderer(VkContext& ctx, SkyPaletteEngine& palette);
    ~WeatherRenderer();

    bool init(AssetDecodeFn decoder);
    void destroy();

    bool resize(uint32_t width, uint32_t height);
    bool renderFrame(float dtRaw, SharedEngineState& shared);

private:
    struct TextureEntry {
        AllocatedImage img;
        VkDescriptorSet descSet = VK_NULL_HANDLE; // tex1SetLayout_
        float aspect = 1.0f;
        bool valid() const { return img.view != VK_NULL_HANDLE; }
    };

    struct CloudPair {
        AllocatedImage pos;
        AllocatedImage neg;
        VkDescriptorSet descSet = VK_NULL_HANDLE; // tex2SetLayout_
        float aspect = 1.0f;
    };

    struct CloudParticle {
        float xNorm, yNorm, speedNorm, sizeWFrac;
        int variant;
        float alpha, seed;
        int layer;
    };
    struct RainDrop {
        float x, y, speed, len;
        int col;
        float alpha;
        bool isBg;
    };
    struct SplashDrop {
        bool active;
        float x, y, vx, vy, life, maxLife, size;
    };
    struct SnowFlake {
        float x, y, speed, size;
        int cell;
        float phase, sway, rot, rotSpd;
        bool isBg;
    };
    struct StarPt {
        float x, y, size, phase, freq, baseAlpha, warm;
    };
    struct ShootingStar {
        bool active;
        float x, y, vx, vy, life, maxLife, len;
    };
    struct WindRibbon {
        float x, y, w, h, progress, fps, cooldown, alpha, rot;
        int depth;
        float alphaBoost;
    };
    struct DustMote {
        float x, y, speed, size, phase, alpha;
    };

    struct SpriteBatch {
        VkDescriptorSet texSet = VK_NULL_HANDLE;
        bool additive = false;
        uint32_t start = 0;
        uint32_t count = 0;
    };

    struct CloudDrawCmd {
        VkDescriptorSet texSet = VK_NULL_HANDLE;
        uint32_t dataIdx = 0;
    };

    struct MoonDrawCmd {
        VkDescriptorSet texSet = VK_NULL_HANDLE;
        MoonPushConstants pc{};
    };

    struct FrameSync {
        VkCommandPool cmdPool = VK_NULL_HANDLE;
        VkCommandBuffer cmdBuf = VK_NULL_HANDLE;
        VkSemaphore imageAvail = VK_NULL_HANDLE;
        VkSemaphore renderDone = VK_NULL_HANDLE;
        VkFence inFlight = VK_NULL_HANDLE;

        AllocatedBuffer cloudBuf;
        AllocatedBuffer spriteBuf;
        AllocatedBuffer glassBuf;
        AllocatedBuffer lumBuf;

        VkDescriptorSet cloudSsboSet = VK_NULL_HANDLE;
        VkDescriptorSet spriteSsboSet = VK_NULL_HANDLE;
        VkDescriptorSet glassSsboSet = VK_NULL_HANDLE;
        VkDescriptorSet lumCompSet = VK_NULL_HANDLE;
    };

    VkContext& ctx_;
    SkyPaletteEngine& palette_;

    bool initialized_ = false;
    uint32_t width_ = 0;
    uint32_t height_ = 0;
    uint32_t blurW_ = 0;
    uint32_t blurH_ = 0;
    uint32_t currentFrame_ = 0;

    // Render passes
    VkRenderPass sceneRenderPass_ = VK_NULL_HANDLE;
    VkRenderPass presentRenderPass_ = VK_NULL_HANDLE;

    // Offscreen targets
    AllocatedImage sceneImg_;
    VkFramebuffer sceneFb_ = VK_NULL_HANDLE;
    AllocatedImage blurImgA_;
    AllocatedImage blurImgB_;
    std::vector<VkFramebuffer> swapchainFbs_;

    // Descriptor layouts & pool
    VkDescriptorPool descPool_ = VK_NULL_HANDLE;
    VkDescriptorSetLayout tex1Layout_ = VK_NULL_HANDLE;
    VkDescriptorSetLayout tex2Layout_ = VK_NULL_HANDLE;
    VkDescriptorSetLayout tex3Layout_ = VK_NULL_HANDLE;
    VkDescriptorSetLayout ssboLayout_ = VK_NULL_HANDLE;
    VkDescriptorSetLayout blurCompLayout_ = VK_NULL_HANDLE;
    VkDescriptorSetLayout lumCompLayout_ = VK_NULL_HANDLE;

    // Static descriptor sets updated on resize
    VkDescriptorSet blurSetH1_ = VK_NULL_HANDLE; // scene -> A
    VkDescriptorSet blurSetV1_ = VK_NULL_HANDLE; // A -> B
    VkDescriptorSet blurSetH2_ = VK_NULL_HANDLE; // B -> A
    VkDescriptorSet blurSetV2_ = VK_NULL_HANDLE; // A -> B
    VkDescriptorSet presentTexSet_ = VK_NULL_HANDLE; // scene + B
    VkDescriptorSet depthScrimTexSet_ = VK_NULL_HANDLE; // B

    // Cached-glyph Liquid Glass text mask slots (0 = Hero Clock, 1 = Top Subtitle)
    AllocatedImage textMaskImg_[MAX_TEXT_LAYERS];
    VkDescriptorSet textMaskSet_[MAX_TEXT_LAYERS] = {VK_NULL_HANDLE, VK_NULL_HANDLE};

    // Pipeline layouts & pipelines
    VkPipelineLayout skyLayout_ = VK_NULL_HANDLE;
    VkPipeline skyPipe_ = VK_NULL_HANDLE;

    VkPipelineLayout cloudLayout_ = VK_NULL_HANDLE;
    VkPipeline cloudPipe_ = VK_NULL_HANDLE;

    VkPipelineLayout moonLayout_ = VK_NULL_HANDLE;
    VkPipeline moonPipe_ = VK_NULL_HANDLE;

    VkPipelineLayout spriteLayout_ = VK_NULL_HANDLE;
    VkPipeline spriteAlphaPipe_ = VK_NULL_HANDLE;
    VkPipeline spriteAddPipe_ = VK_NULL_HANDLE;

    VkPipelineLayout blurCompLayoutPipe_ = VK_NULL_HANDLE;
    VkPipeline blurCompPipe_ = VK_NULL_HANDLE;

    VkPipelineLayout lumCompLayoutPipe_ = VK_NULL_HANDLE;
    VkPipeline lumCompPipe_ = VK_NULL_HANDLE;

    VkPipelineLayout compositeLayout_ = VK_NULL_HANDLE;
    VkPipeline compositePipe_ = VK_NULL_HANDLE;

    VkPipelineLayout edgeGradLayout_ = VK_NULL_HANDLE;
    VkPipeline edgeGradPipe_ = VK_NULL_HANDLE;

    VkPipelineLayout depthScrimLayout_ = VK_NULL_HANDLE;
    VkPipeline depthScrimPipe_ = VK_NULL_HANDLE;

    VkPipelineLayout clockLayout_ = VK_NULL_HANDLE;
    VkPipeline clockPipe_ = VK_NULL_HANDLE;

    VkPipelineLayout glassLayout_ = VK_NULL_HANDLE;
    VkPipeline glassPipe_ = VK_NULL_HANDLE;

    FrameSync frames_[MAX_FRAMES_IN_FLIGHT];

    // Weather textures
    std::vector<CloudPair> cumulusL_, cumulusM_;
    std::vector<CloudPair> cirroL_, cirroS_;
    std::vector<CloudPair> stratusBlanket_, nimboL_;
    std::vector<CloudPair> altoBlanket_, altoL_, altoS_;
    std::vector<CloudPair> wispy_, cumulonimbusS_;
    std::vector<CloudPair> cirrusBlanket_, cirrusL_, cirrusS_;

    TextureEntry texSunSpike_, texSunSpikeBlurred_, texSunSpikeExBlurred_;
    TextureEntry texSunRainbow_, texSunRay_, texLensFlare_, texFringe_;
    TextureEntry texRain_, texRainBg_, texSnow_, texSnowBg_, texWind_;
    TextureEntry texMoonFull_, texMoonCrescent_;
    TextureEntry texSpark_, texShootingStar_, texNebula_;

    // Simulation state
    std::mt19937 rng_{42};
    std::uniform_real_distribution<float> dist01_{0.0f, 1.0f};
    float rand01() { return dist01_(rng_); }
    int randInt(int n) { return (n <= 0) ? 0 : static_cast<int>(rng_() % static_cast<uint32_t>(n)); }

    enum class WeatherTransPhase { IDLE, FADE_OUT, GRADIENT_LERP, FADE_IN };

    PaletteResult curPalette_;
    PaletteResult tgtPalette_;
    PaletteResult transStartPalette_;
    bool paletteInit_ = false;
    float curSolarDeg_ = 56.0f;
    bool solarInit_ = false;
    std::string displayBiome_ = "NORMAL";
    std::string targetBiome_ = "NORMAL";
    WeatherTransPhase transPhase_ = WeatherTransPhase::IDLE;
    float transT_ = 0.0f;
    float elementAlpha_ = 1.0f;
    float regimeWeights_[4] = {1.0f, 0.0f, 0.0f, 0.0f};
    float timeSec_ = 0.0f;
    float blanketScroll_ = 0.0f;
    float nextMeteorTime_ = 2.0f;

    std::vector<CloudParticle> cloudParticles_;
    std::vector<RainDrop> rainDrops_;
    std::vector<SplashDrop> splashes_;
    std::vector<SnowFlake> snowFlakes_;
    std::vector<StarPt> stars_;
    std::vector<ShootingStar> meteors_;
    std::vector<WindRibbon> windRibbons_;
    std::vector<DustMote> dustMotes_;
    std::vector<DustMote> embers_;

    // Per-frame scratch lists (zero heap churn after warmup)
    WeatherSnapshot snapWeather_;
    std::vector<GlassSurface> snapGlass_;
    std::vector<GlassSurface> glassLayer0_;
    std::vector<GlassSurface> glassLayer1_;
    std::vector<GlassSurface> glassLayer2_;
    TextLayerState snapText_[MAX_TEXT_LAYERS];
    std::vector<CardCollider> activeColliders_;
    std::vector<CloudDrawData> cloudDataList_;
    std::vector<CloudDrawCmd> cloudCmdList_;
    std::vector<MoonDrawCmd> moonCmdList_;
    std::vector<SpriteInstance> spriteDataList_;
    std::vector<SpriteBatch> spriteBatches_;

    // FPS / stats tracking
    float smoothedFps_ = 60.0f;
    float smoothedMs_ = 16.6f;
    float lastAvgLum_ = 0.45f;
    float lastClockLum_ = 0.45f;
    uint32_t lastDrawCalls_ = 0;

    // Setup helpers
    bool createDescriptorLayoutsAndPool();
    bool createRenderPasses();
    bool createPipelines();
    bool createFrameSyncObjects();
    bool createSizeDependentResources(uint32_t w, uint32_t h);
    void destroySizeDependentResources();
    void updateResizeDescriptors();

    bool loadAllTextures(const AssetDecodeFn& decoder);
    TextureEntry loadTexture(const AssetDecodeFn& decoder, const std::string& path, bool repeatX = false);
    void loadCloudGroup(const AssetDecodeFn& decoder, const std::string& prefix, int count,
                        std::vector<CloudPair>& out, bool repeatX = false);

    VkDescriptorSet allocSet(VkDescriptorSetLayout layout);
    void writeTex1Set(VkDescriptorSet set, VkImageView view, VkSampler sampler);
    void writeTex2Set(VkDescriptorSet set, VkImageView view0, VkSampler samp0, VkImageView view1, VkSampler samp1);
    void writeTex3Set(VkDescriptorSet set, VkImageView view0, VkSampler samp0,
                      VkImageView view1, VkSampler samp1, VkImageView view2, VkSampler samp2);
    void writeSsboSet(VkDescriptorSet set, VkBuffer buf, VkDeviceSize size);
    void writeBlurCompSet(VkDescriptorSet set, VkImageView srcView, VkSampler samp, VkImageView dstImgView);
    void writeLumCompSet(VkDescriptorSet set, VkImageView blurView, VkSampler samp, VkBuffer outBuf, VkDeviceSize size);

    void initParticles();
    void randomizeWindRibbon(WindRibbon& wr, bool initial);

    // Scene building (populates command lists before recording)
    float resolveTargetSolarDeg(const WeatherSnapshot& ws) const;
    void queueSprite(const TextureEntry& tex, float cx, float cy, float w, float h, float rot,
                     float u0, float v0, float uw, float vh,
                     float r, float g, float b, float a,
                     bool additive, bool useLumaAsAlpha = false, float alphaBoost = 1.0f);
    void queueCloud(const CloudPair& pair, float cx, float cy, float w, float h,
                    float ambR, float ambG, float ambB,
                    float sunR, float sunG, float sunB,
                    float fillR, float fillG, float fillB,
                    float rimR, float rimG, float rimB,
                    float dirX, float dirY, float dirZ,
                    float tintR, float tintG, float tintB, float tintA,
                    float brightness, float useLighting, float glitchMode, float seed,
                    float tileX = 1.0f, float scrollX = 0.0f,
                    float thinCloud = 0.0f,
                    float scrX = 0.28f, float scrY = 0.055f, float scrGlow = 0.0f);
    void queueMoon(float xFrac, float yFrac, float sizeWFrac, float brightenDarks,
                   float tr, float tg, float tb, const TextureEntry& tex, float alpha = 0.96f);

    void buildSunRig(bool isGolden, bool isPM, float elev, float intensity, float unwrappedDeg = 56.0f, bool pinnedPos = false);
    void buildRainMistShafts(float alpha = 0.18f);
    void buildCloudBlanket(const std::vector<CloudPair>& list, float yFrac, float hFrac, float speed, float ta,
                           const float shd[3], const float mid[3], const float sun[3], const float rim[3],
                           float dirX, float dirY, float dirZ, float thinCloud);
    void buildStormClouds(float dt, bool paused,
                          const std::vector<CloudPair>& bgList, const std::vector<CloudPair>& fgList,
                          const float shd[3], const float mid[3], const float sun[3], const float rim[3],
                          float dirX, float dirY, float dirZ, float thinCloud, float alpha);
    void spawnSplash(float x, float y);
    void buildRain(float dt, bool paused);
    void buildSnow(float dt, bool paused);
    void buildSkyCloudRegime(float dt, bool paused, float alphaMul, float nightFactor,
                             float twilightFactor, bool isPM, float speedMul, float curSolarDeg);
    void buildWindRibbons(float dt, bool paused, float r, float g, float b, float aMul);
    void buildSandstormSheets(float dt, bool paused, float nightFactor, float twilightFactor);
    void buildDustGrains(float dt, bool paused, float nightFactor);
    void buildHellClouds(float dt, bool paused);
    void buildCorruptionClouds(float dt, bool paused);
    void buildAuroraClouds(float dt, bool paused);
    void buildLostForestMist(float dt, bool paused);
    void buildDreamspaceClouds(float dt, bool paused);
    void buildRadiantForestClouds(float dt, bool paused);
    void buildHeavenClouds(float dt, bool paused);
    void buildNullMist(float dt, bool paused);
    void buildGlitchClouds(float dt, bool paused);
    void buildNebula(float r, float g, float b, float a);
    void buildStars(float intensity, float glowBoost, float twilightMask = 0.0f);
    void buildShootingStars(float dt, bool paused, float spawnChancePerSec);
    void buildRisingMotes(float dt, bool paused, float r, float g, float b, float aMul);
};

} // namespace fmvk
