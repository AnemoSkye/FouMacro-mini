#include "weather_renderer.h"

#include "spv_fullscreen_vert.h"
#include "spv_sky_frag.h"
#include "spv_cloud_vert.h"
#include "spv_cloud_frag.h"
#include "spv_moon_vert.h"
#include "spv_moon_frag.h"
#include "spv_sprite_instanced_vert.h"
#include "spv_sprite_instanced_frag.h"
#include "spv_blur_sep_comp.h"
#include "spv_luminance_comp.h"
#include "spv_present_composite_frag.h"
#include "spv_edge_gradient_frag.h"
#include "spv_depth_scrim_frag.h"
#include "spv_liquid_clock_vert.h"
#include "spv_liquid_clock_frag.h"
#include "spv_liquid_glass_vert.h"
#include "spv_liquid_glass_frag.h"

#include <android/log.h>
#include <algorithm>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <cstring>

#define LOG_TAG "FouMacroVK"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace fmvk {

namespace {
constexpr float PI_F = 3.14159265359f;

inline float smoothstepF(float edge0, float edge1, float x) {
    float t = std::clamp((x - edge0) / (edge1 - edge0), 0.0f, 1.0f);
    return t * t * (3.0f - 2.0f * t);
}

inline float lerpF(float a, float b, float t) {
    return a + (b - a) * std::clamp(t, 0.0f, 1.0f);
}

inline bool containsSub(const std::string& haystack, const char* needle) {
    return haystack.find(needle) != std::string::npos;
}

inline std::string toLowerAscii(std::string s) {
    for (char& ch : s) {
        if (ch >= 'A' && ch <= 'Z') ch = static_cast<char>(ch + ('a' - 'A'));
    }
    return s;
}

VkPipelineShaderStageCreateInfo makeStage(VkShaderStageFlagBits stage, VkShaderModule mod) {
    VkPipelineShaderStageCreateInfo si{};
    si.sType = VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO;
    si.stage = stage;
    si.module = mod;
    si.pName = "main";
    return si;
}

VkPipelineColorBlendAttachmentState blendNone() {
    VkPipelineColorBlendAttachmentState a{};
    a.blendEnable = VK_FALSE;
    a.colorWriteMask = VK_COLOR_COMPONENT_R_BIT | VK_COLOR_COMPONENT_G_BIT |
                       VK_COLOR_COMPONENT_B_BIT | VK_COLOR_COMPONENT_A_BIT;
    return a;
}

VkPipelineColorBlendAttachmentState blendStandardAlpha() {
    VkPipelineColorBlendAttachmentState a{};
    a.blendEnable = VK_TRUE;
    a.srcColorBlendFactor = VK_BLEND_FACTOR_SRC_ALPHA;
    a.dstColorBlendFactor = VK_BLEND_FACTOR_ONE_MINUS_SRC_ALPHA;
    a.colorBlendOp = VK_BLEND_OP_ADD;
    a.srcAlphaBlendFactor = VK_BLEND_FACTOR_ONE;
    a.dstAlphaBlendFactor = VK_BLEND_FACTOR_ONE_MINUS_SRC_ALPHA;
    a.alphaBlendOp = VK_BLEND_OP_ADD;
    a.colorWriteMask = VK_COLOR_COMPONENT_R_BIT | VK_COLOR_COMPONENT_G_BIT |
                       VK_COLOR_COMPONENT_B_BIT | VK_COLOR_COMPONENT_A_BIT;
    return a;
}

VkPipelineColorBlendAttachmentState blendAdditive() {
    VkPipelineColorBlendAttachmentState a{};
    a.blendEnable = VK_TRUE;
    a.srcColorBlendFactor = VK_BLEND_FACTOR_SRC_ALPHA;
    a.dstColorBlendFactor = VK_BLEND_FACTOR_ONE;
    a.colorBlendOp = VK_BLEND_OP_ADD;
    a.srcAlphaBlendFactor = VK_BLEND_FACTOR_ONE;
    a.dstAlphaBlendFactor = VK_BLEND_FACTOR_ONE_MINUS_SRC_ALPHA;
    a.alphaBlendOp = VK_BLEND_OP_ADD;
    a.colorWriteMask = VK_COLOR_COMPONENT_R_BIT | VK_COLOR_COMPONENT_G_BIT |
                       VK_COLOR_COMPONENT_B_BIT | VK_COLOR_COMPONENT_A_BIT;
    return a;
}

VkPipelineColorBlendAttachmentState blendMoon() {
    VkPipelineColorBlendAttachmentState a{};
    a.blendEnable = VK_TRUE;
    a.srcColorBlendFactor = VK_BLEND_FACTOR_ONE;
    a.dstColorBlendFactor = VK_BLEND_FACTOR_ONE_MINUS_SRC_COLOR;
    a.colorBlendOp = VK_BLEND_OP_ADD;
    a.srcAlphaBlendFactor = VK_BLEND_FACTOR_ONE;
    a.dstAlphaBlendFactor = VK_BLEND_FACTOR_ONE_MINUS_SRC_ALPHA;
    a.alphaBlendOp = VK_BLEND_OP_ADD;
    a.colorWriteMask = VK_COLOR_COMPONENT_R_BIT | VK_COLOR_COMPONENT_G_BIT |
                       VK_COLOR_COMPONENT_B_BIT | VK_COLOR_COMPONENT_A_BIT;
    return a;
}

VkPipeline createGraphicsPipeline(VkDevice dev,
                                  VkRenderPass renderPass,
                                  VkPipelineLayout layout,
                                  VkShaderModule vertMod,
                                  VkShaderModule fragMod,
                                  VkPrimitiveTopology topology,
                                  const VkPipelineColorBlendAttachmentState& blendState) {
    VkPipelineShaderStageCreateInfo stages[2] = {
        makeStage(VK_SHADER_STAGE_VERTEX_BIT, vertMod),
        makeStage(VK_SHADER_STAGE_FRAGMENT_BIT, fragMod),
    };

    VkPipelineVertexInputStateCreateInfo vi{};
    vi.sType = VK_STRUCTURE_TYPE_PIPELINE_VERTEX_INPUT_STATE_CREATE_INFO;

    VkPipelineInputAssemblyStateCreateInfo ia{};
    ia.sType = VK_STRUCTURE_TYPE_PIPELINE_INPUT_ASSEMBLY_STATE_CREATE_INFO;
    ia.topology = topology;

    VkPipelineViewportStateCreateInfo vp{};
    vp.sType = VK_STRUCTURE_TYPE_PIPELINE_VIEWPORT_STATE_CREATE_INFO;
    vp.viewportCount = 1;
    vp.scissorCount = 1;

    VkPipelineRasterizationStateCreateInfo rs{};
    rs.sType = VK_STRUCTURE_TYPE_PIPELINE_RASTERIZATION_STATE_CREATE_INFO;
    rs.polygonMode = VK_POLYGON_MODE_FILL;
    rs.cullMode = VK_CULL_MODE_NONE;
    rs.frontFace = VK_FRONT_FACE_COUNTER_CLOCKWISE;
    rs.lineWidth = 1.0f;

    VkPipelineMultisampleStateCreateInfo ms{};
    ms.sType = VK_STRUCTURE_TYPE_PIPELINE_MULTISAMPLE_STATE_CREATE_INFO;
    ms.rasterizationSamples = VK_SAMPLE_COUNT_1_BIT;

    VkPipelineColorBlendStateCreateInfo cb{};
    cb.sType = VK_STRUCTURE_TYPE_PIPELINE_COLOR_BLEND_STATE_CREATE_INFO;
    cb.attachmentCount = 1;
    cb.pAttachments = &blendState;

    VkDynamicState dynStates[2] = {VK_DYNAMIC_STATE_VIEWPORT, VK_DYNAMIC_STATE_SCISSOR};
    VkPipelineDynamicStateCreateInfo ds{};
    ds.sType = VK_STRUCTURE_TYPE_PIPELINE_DYNAMIC_STATE_CREATE_INFO;
    ds.dynamicStateCount = 2;
    ds.pDynamicStates = dynStates;

    VkGraphicsPipelineCreateInfo pci{};
    pci.sType = VK_STRUCTURE_TYPE_GRAPHICS_PIPELINE_CREATE_INFO;
    pci.stageCount = 2;
    pci.pStages = stages;
    pci.pVertexInputState = &vi;
    pci.pInputAssemblyState = &ia;
    pci.pViewportState = &vp;
    pci.pRasterizationState = &rs;
    pci.pMultisampleState = &ms;
    pci.pColorBlendState = &cb;
    pci.pDynamicState = &ds;
    pci.layout = layout;
    pci.renderPass = renderPass;
    pci.subpass = 0;

    VkPipeline pipe = VK_NULL_HANDLE;
    if (vkCreateGraphicsPipelines(dev, VK_NULL_HANDLE, 1, &pci, nullptr, &pipe) != VK_SUCCESS) {
        LOGE("vkCreateGraphicsPipelines failed");
        return VK_NULL_HANDLE;
    }
    return pipe;
}

} // namespace

WeatherRenderer::WeatherRenderer(VkContext& ctx, SkyPaletteEngine& palette)
    : ctx_(ctx), palette_(palette) {
    cloudDataList_.reserve(MAX_CLOUDS);
    cloudCmdList_.reserve(MAX_CLOUDS);
    moonCmdList_.reserve(4);
    spriteDataList_.reserve(MAX_SPRITES);
    spriteBatches_.reserve(64);
    activeColliders_.reserve(MAX_COLLIDERS);
    glassLayer0_.reserve(MAX_GLASS_SURFACES);
    glassLayer1_.reserve(MAX_GLASS_SURFACES);
    glassLayer2_.reserve(MAX_GLASS_SURFACES);
}

WeatherRenderer::~WeatherRenderer() {
    destroy();
}

bool WeatherRenderer::init(AssetDecodeFn decoder) {
    if (initialized_) return true;

    if (!createDescriptorLayoutsAndPool()) return false;
    if (!createRenderPasses()) return false;
    if (!createPipelines()) return false;
    if (!createFrameSyncObjects()) return false;
    if (!loadAllTextures(decoder)) {
        LOGW("Some weather textures failed to load; continuing with available assets");
    }
    initParticles();

    blurSetH1_ = allocSet(blurCompLayout_);
    blurSetV1_ = allocSet(blurCompLayout_);
    blurSetH2_ = allocSet(blurCompLayout_);
    blurSetV2_ = allocSet(blurCompLayout_);
    presentTexSet_ = allocSet(tex2Layout_);
    depthScrimTexSet_ = allocSet(tex1Layout_);

    // Create 1x1 transparent fallback mask for each text slot until Kotlin uploads rasterized glyphs
    const uint8_t emptyPx[4] = {0, 0, 0, 0};
    for (uint32_t i = 0; i < MAX_TEXT_LAYERS; ++i) {
        ctx_.uploadTextureRgba(emptyPx, 1, 1, false, textMaskImg_[i]);
        textMaskSet_[i] = allocSet(tex3Layout_);
    }

    if (!createSizeDependentResources(ctx_.swapchainExtent.width, ctx_.swapchainExtent.height)) {
        return false;
    }

    initialized_ = true;
    LOGI("WeatherRenderer initialized (%ux%u, blur %ux%u)", width_, height_, blurW_, blurH_);
    return true;
}

void WeatherRenderer::destroy() {
    if (ctx_.device == VK_NULL_HANDLE) return;
    vkDeviceWaitIdle(ctx_.device);

    destroySizeDependentResources();

    for (auto& f : frames_) {
        ctx_.destroyBuffer(f.cloudBuf);
        ctx_.destroyBuffer(f.spriteBuf);
        ctx_.destroyBuffer(f.glassBuf);
        ctx_.destroyBuffer(f.lumBuf);
        if (f.imageAvail) vkDestroySemaphore(ctx_.device, f.imageAvail, nullptr);
        if (f.renderDone) vkDestroySemaphore(ctx_.device, f.renderDone, nullptr);
        if (f.inFlight) vkDestroyFence(ctx_.device, f.inFlight, nullptr);
        if (f.cmdPool) vkDestroyCommandPool(ctx_.device, f.cmdPool, nullptr);
        f = FrameSync{};
    }

    auto destroyCloudVec = [&](std::vector<CloudPair>& vec) {
        for (auto& p : vec) {
            ctx_.destroyImage(p.pos);
            ctx_.destroyImage(p.neg);
        }
        vec.clear();
    };
    destroyCloudVec(cumulusL_);
    destroyCloudVec(cumulusM_);
    destroyCloudVec(cirroL_);
    destroyCloudVec(cirroS_);
    destroyCloudVec(stratusBlanket_);
    destroyCloudVec(nimboL_);
    destroyCloudVec(altoBlanket_);
    destroyCloudVec(altoL_);
    destroyCloudVec(altoS_);
    destroyCloudVec(wispy_);
    destroyCloudVec(cumulonimbusS_);
    destroyCloudVec(cirrusBlanket_);
    destroyCloudVec(cirrusL_);
    destroyCloudVec(cirrusS_);

    TextureEntry* texes[] = {
        &texSunSpike_, &texSunSpikeBlurred_, &texSunSpikeExBlurred_,
        &texSunRainbow_, &texSunRay_, &texLensFlare_, &texFringe_,
        &texRain_, &texRainBg_, &texSnow_, &texSnowBg_, &texWind_,
        &texMoonFull_, &texMoonCrescent_,
        &texSpark_, &texShootingStar_, &texNebula_,
    };
    for (auto* t : texes) ctx_.destroyImage(t->img);
    for (uint32_t i = 0; i < MAX_TEXT_LAYERS; ++i) ctx_.destroyImage(textMaskImg_[i]);

    auto killPipe = [&](VkPipeline& p) {
        if (p) { vkDestroyPipeline(ctx_.device, p, nullptr); p = VK_NULL_HANDLE; }
    };
    auto killLayout = [&](VkPipelineLayout& l) {
        if (l) { vkDestroyPipelineLayout(ctx_.device, l, nullptr); l = VK_NULL_HANDLE; }
    };

    killPipe(skyPipe_); killLayout(skyLayout_);
    killPipe(cloudPipe_); killLayout(cloudLayout_);
    killPipe(moonPipe_); killLayout(moonLayout_);
    killPipe(spriteAlphaPipe_); killPipe(spriteAddPipe_); killLayout(spriteLayout_);
    killPipe(blurCompPipe_); killLayout(blurCompLayoutPipe_);
    killPipe(lumCompPipe_); killLayout(lumCompLayoutPipe_);
    killPipe(compositePipe_); killLayout(compositeLayout_);
    killPipe(edgeGradPipe_); killLayout(edgeGradLayout_);
    killPipe(depthScrimPipe_); killLayout(depthScrimLayout_);
    killPipe(clockPipe_); killLayout(clockLayout_);
    killPipe(glassPipe_); killLayout(glassLayout_);

    if (sceneRenderPass_) { vkDestroyRenderPass(ctx_.device, sceneRenderPass_, nullptr); sceneRenderPass_ = VK_NULL_HANDLE; }
    if (presentRenderPass_) { vkDestroyRenderPass(ctx_.device, presentRenderPass_, nullptr); presentRenderPass_ = VK_NULL_HANDLE; }

    auto killDsl = [&](VkDescriptorSetLayout& d) {
        if (d) { vkDestroyDescriptorSetLayout(ctx_.device, d, nullptr); d = VK_NULL_HANDLE; }
    };
    killDsl(tex1Layout_);
    killDsl(tex2Layout_);
    killDsl(tex3Layout_);
    killDsl(ssboLayout_);
    killDsl(blurCompLayout_);
    killDsl(lumCompLayout_);

    if (descPool_) {
        vkDestroyDescriptorPool(ctx_.device, descPool_, nullptr);
        descPool_ = VK_NULL_HANDLE;
    }

    initialized_ = false;
}

bool WeatherRenderer::resize(uint32_t width, uint32_t height) {
    if (!initialized_) return true;
    vkDeviceWaitIdle(ctx_.device);
    destroySizeDependentResources();
    return createSizeDependentResources(width, height);
}

bool WeatherRenderer::createDescriptorLayoutsAndPool() {
    auto createDsl = [&](const std::vector<VkDescriptorSetLayoutBinding>& bindings, VkDescriptorSetLayout& out) {
        VkDescriptorSetLayoutCreateInfo ci{};
        ci.sType = VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO;
        ci.bindingCount = static_cast<uint32_t>(bindings.size());
        ci.pBindings = bindings.data();
        return vkCreateDescriptorSetLayout(ctx_.device, &ci, nullptr, &out) == VK_SUCCESS;
    };

    if (!createDsl({{0, VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER, 1, VK_SHADER_STAGE_FRAGMENT_BIT, nullptr}}, tex1Layout_))
        return false;
    if (!createDsl({
        {0, VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER, 1, VK_SHADER_STAGE_FRAGMENT_BIT, nullptr},
        {1, VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER, 1, VK_SHADER_STAGE_FRAGMENT_BIT, nullptr},
    }, tex2Layout_)) return false;
    if (!createDsl({
        {0, VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER, 1, VK_SHADER_STAGE_FRAGMENT_BIT, nullptr},
        {1, VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER, 1, VK_SHADER_STAGE_FRAGMENT_BIT, nullptr},
        {2, VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER, 1, VK_SHADER_STAGE_FRAGMENT_BIT, nullptr},
    }, tex3Layout_)) return false;
    if (!createDsl({{0, VK_DESCRIPTOR_TYPE_STORAGE_BUFFER, 1, VK_SHADER_STAGE_VERTEX_BIT | VK_SHADER_STAGE_FRAGMENT_BIT, nullptr}}, ssboLayout_))
        return false;
    if (!createDsl({
        {0, VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER, 1, VK_SHADER_STAGE_COMPUTE_BIT, nullptr},
        {1, VK_DESCRIPTOR_TYPE_STORAGE_IMAGE, 1, VK_SHADER_STAGE_COMPUTE_BIT, nullptr},
    }, blurCompLayout_)) return false;
    if (!createDsl({
        {0, VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER, 1, VK_SHADER_STAGE_COMPUTE_BIT, nullptr},
        {1, VK_DESCRIPTOR_TYPE_STORAGE_BUFFER, 1, VK_SHADER_STAGE_COMPUTE_BIT, nullptr},
    }, lumCompLayout_)) return false;

    VkDescriptorPoolSize sizes[] = {
        {VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER, 320},
        {VK_DESCRIPTOR_TYPE_STORAGE_BUFFER, 32},
        {VK_DESCRIPTOR_TYPE_STORAGE_IMAGE, 16},
    };
    VkDescriptorPoolCreateInfo pci{};
    pci.sType = VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO;
    pci.maxSets = 256;
    pci.poolSizeCount = 3;
    pci.pPoolSizes = sizes;
    return vkCreateDescriptorPool(ctx_.device, &pci, nullptr, &descPool_) == VK_SUCCESS;
}

bool WeatherRenderer::createRenderPasses() {
    // Pass 1: Scene offscreen render pass (UNORM -> SHADER_READ_ONLY_OPTIMAL)
    {
        VkAttachmentDescription att{};
        att.format = VK_FORMAT_R8G8B8A8_UNORM;
        att.samples = VK_SAMPLE_COUNT_1_BIT;
        att.loadOp = VK_ATTACHMENT_LOAD_OP_DONT_CARE;
        att.storeOp = VK_ATTACHMENT_STORE_OP_STORE;
        att.stencilLoadOp = VK_ATTACHMENT_LOAD_OP_DONT_CARE;
        att.stencilStoreOp = VK_ATTACHMENT_STORE_OP_DONT_CARE;
        att.initialLayout = VK_IMAGE_LAYOUT_UNDEFINED;
        att.finalLayout = VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL;

        VkAttachmentReference ref{0, VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL};
        VkSubpassDescription sp{};
        sp.pipelineBindPoint = VK_PIPELINE_BIND_POINT_GRAPHICS;
        sp.colorAttachmentCount = 1;
        sp.pColorAttachments = &ref;

        VkSubpassDependency dep{};
        dep.srcSubpass = 0;
        dep.dstSubpass = VK_SUBPASS_EXTERNAL;
        dep.srcStageMask = VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT;
        dep.dstStageMask = VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT | VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT;
        dep.srcAccessMask = VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT;
        dep.dstAccessMask = VK_ACCESS_SHADER_READ_BIT;

        VkRenderPassCreateInfo rpi{};
        rpi.sType = VK_STRUCTURE_TYPE_RENDER_PASS_CREATE_INFO;
        rpi.attachmentCount = 1;
        rpi.pAttachments = &att;
        rpi.subpassCount = 1;
        rpi.pSubpasses = &sp;
        rpi.dependencyCount = 1;
        rpi.pDependencies = &dep;
        if (vkCreateRenderPass(ctx_.device, &rpi, nullptr, &sceneRenderPass_) != VK_SUCCESS) return false;
    }

    // Pass 3: Present render pass (swapchain format -> PRESENT_SRC_KHR)
    {
        VkAttachmentDescription att{};
        att.format = ctx_.swapchainFormat;
        att.samples = VK_SAMPLE_COUNT_1_BIT;
        att.loadOp = VK_ATTACHMENT_LOAD_OP_DONT_CARE;
        att.storeOp = VK_ATTACHMENT_STORE_OP_STORE;
        att.stencilLoadOp = VK_ATTACHMENT_LOAD_OP_DONT_CARE;
        att.stencilStoreOp = VK_ATTACHMENT_STORE_OP_DONT_CARE;
        att.initialLayout = VK_IMAGE_LAYOUT_UNDEFINED;
        att.finalLayout = VK_IMAGE_LAYOUT_PRESENT_SRC_KHR;

        VkAttachmentReference ref{0, VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL};
        VkSubpassDescription sp{};
        sp.pipelineBindPoint = VK_PIPELINE_BIND_POINT_GRAPHICS;
        sp.colorAttachmentCount = 1;
        sp.pColorAttachments = &ref;

        VkSubpassDependency dep{};
        dep.srcSubpass = VK_SUBPASS_EXTERNAL;
        dep.dstSubpass = 0;
        dep.srcStageMask = VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT;
        dep.dstStageMask = VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT;
        dep.srcAccessMask = 0;
        dep.dstAccessMask = VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT;

        VkRenderPassCreateInfo rpi{};
        rpi.sType = VK_STRUCTURE_TYPE_RENDER_PASS_CREATE_INFO;
        rpi.attachmentCount = 1;
        rpi.pAttachments = &att;
        rpi.subpassCount = 1;
        rpi.pSubpasses = &sp;
        rpi.dependencyCount = 1;
        rpi.pDependencies = &dep;
        if (vkCreateRenderPass(ctx_.device, &rpi, nullptr, &presentRenderPass_) != VK_SUCCESS) return false;
    }

    return true;
}

bool WeatherRenderer::createPipelines() {
    auto createPipeLayout = [&](const std::vector<VkDescriptorSetLayout>& sets,
                                const std::vector<VkPushConstantRange>& pcs,
                                VkPipelineLayout& out) {
        VkPipelineLayoutCreateInfo ci{};
        ci.sType = VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO;
        ci.setLayoutCount = static_cast<uint32_t>(sets.size());
        ci.pSetLayouts = sets.data();
        ci.pushConstantRangeCount = static_cast<uint32_t>(pcs.size());
        ci.pPushConstantRanges = pcs.data();
        return vkCreatePipelineLayout(ctx_.device, &ci, nullptr, &out) == VK_SUCCESS;
    };

    VkShaderModule fullVert = ctx_.createShaderModule(spv_fullscreen_vert, spv_fullscreen_vert_size);
    VkShaderModule skyFrag = ctx_.createShaderModule(spv_sky_frag, spv_sky_frag_size);
    VkShaderModule cloudVert = ctx_.createShaderModule(spv_cloud_vert, spv_cloud_vert_size);
    VkShaderModule cloudFrag = ctx_.createShaderModule(spv_cloud_frag, spv_cloud_frag_size);
    VkShaderModule moonVert = ctx_.createShaderModule(spv_moon_vert, spv_moon_vert_size);
    VkShaderModule moonFrag = ctx_.createShaderModule(spv_moon_frag, spv_moon_frag_size);
    VkShaderModule sprVert = ctx_.createShaderModule(spv_sprite_instanced_vert, spv_sprite_instanced_vert_size);
    VkShaderModule sprFrag = ctx_.createShaderModule(spv_sprite_instanced_frag, spv_sprite_instanced_frag_size);
    VkShaderModule blurComp = ctx_.createShaderModule(spv_blur_sep_comp, spv_blur_sep_comp_size);
    VkShaderModule lumComp = ctx_.createShaderModule(spv_luminance_comp, spv_luminance_comp_size);
    VkShaderModule compFrag = ctx_.createShaderModule(spv_present_composite_frag, spv_present_composite_frag_size);
    VkShaderModule edgeGradFrag = ctx_.createShaderModule(spv_edge_gradient_frag, spv_edge_gradient_frag_size);
    VkShaderModule scrimFrag = ctx_.createShaderModule(spv_depth_scrim_frag, spv_depth_scrim_frag_size);
    VkShaderModule clkVert = ctx_.createShaderModule(spv_liquid_clock_vert, spv_liquid_clock_vert_size);
    VkShaderModule clkFrag = ctx_.createShaderModule(spv_liquid_clock_frag, spv_liquid_clock_frag_size);
    VkShaderModule glassVert = ctx_.createShaderModule(spv_liquid_glass_vert, spv_liquid_glass_vert_size);
    VkShaderModule glassFrag = ctx_.createShaderModule(spv_liquid_glass_frag, spv_liquid_glass_frag_size);

    bool ok = true;
    ok = ok && createPipeLayout({}, {{VK_SHADER_STAGE_FRAGMENT_BIT, 0, sizeof(SkyPushConstants)}}, skyLayout_);
    skyPipe_ = createGraphicsPipeline(ctx_.device, sceneRenderPass_, skyLayout_, fullVert, skyFrag,
                                      VK_PRIMITIVE_TOPOLOGY_TRIANGLE_LIST, blendNone());

    ok = ok && createPipeLayout({tex2Layout_, ssboLayout_}, {{VK_SHADER_STAGE_VERTEX_BIT, 0, sizeof(uint32_t)}}, cloudLayout_);
    cloudPipe_ = createGraphicsPipeline(ctx_.device, sceneRenderPass_, cloudLayout_, cloudVert, cloudFrag,
                                        VK_PRIMITIVE_TOPOLOGY_TRIANGLE_STRIP, blendStandardAlpha());

    ok = ok && createPipeLayout({tex1Layout_}, {{VK_SHADER_STAGE_VERTEX_BIT | VK_SHADER_STAGE_FRAGMENT_BIT, 0, sizeof(MoonPushConstants)}}, moonLayout_);
    moonPipe_ = createGraphicsPipeline(ctx_.device, sceneRenderPass_, moonLayout_, moonVert, moonFrag,
                                       VK_PRIMITIVE_TOPOLOGY_TRIANGLE_STRIP, blendMoon());

    ok = ok && createPipeLayout({tex1Layout_, ssboLayout_}, {{VK_SHADER_STAGE_VERTEX_BIT, 0, sizeof(SpritePushConstants)}}, spriteLayout_);
    spriteAlphaPipe_ = createGraphicsPipeline(ctx_.device, sceneRenderPass_, spriteLayout_, sprVert, sprFrag,
                                              VK_PRIMITIVE_TOPOLOGY_TRIANGLE_STRIP, blendStandardAlpha());
    spriteAddPipe_ = createGraphicsPipeline(ctx_.device, sceneRenderPass_, spriteLayout_, sprVert, sprFrag,
                                            VK_PRIMITIVE_TOPOLOGY_TRIANGLE_STRIP, blendAdditive());

    ok = ok && createPipeLayout({blurCompLayout_}, {{VK_SHADER_STAGE_COMPUTE_BIT, 0, sizeof(BlurPushConstants)}}, blurCompLayoutPipe_);
    {
        VkComputePipelineCreateInfo cci{};
        cci.sType = VK_STRUCTURE_TYPE_COMPUTE_PIPELINE_CREATE_INFO;
        cci.stage = makeStage(VK_SHADER_STAGE_COMPUTE_BIT, blurComp);
        cci.layout = blurCompLayoutPipe_;
        ok = ok && (vkCreateComputePipelines(ctx_.device, VK_NULL_HANDLE, 1, &cci, nullptr, &blurCompPipe_) == VK_SUCCESS);
    }

    ok = ok && createPipeLayout({lumCompLayout_}, {}, lumCompLayoutPipe_);
    {
        VkComputePipelineCreateInfo cci{};
        cci.sType = VK_STRUCTURE_TYPE_COMPUTE_PIPELINE_CREATE_INFO;
        cci.stage = makeStage(VK_SHADER_STAGE_COMPUTE_BIT, lumComp);
        cci.layout = lumCompLayoutPipe_;
        ok = ok && (vkCreateComputePipelines(ctx_.device, VK_NULL_HANDLE, 1, &cci, nullptr, &lumCompPipe_) == VK_SUCCESS);
    }

    ok = ok && createPipeLayout({tex2Layout_}, {{VK_SHADER_STAGE_FRAGMENT_BIT, 0, sizeof(CompositePushConstants)}}, compositeLayout_);
    compositePipe_ = createGraphicsPipeline(ctx_.device, presentRenderPass_, compositeLayout_, fullVert, compFrag,
                                            VK_PRIMITIVE_TOPOLOGY_TRIANGLE_LIST, blendNone());

    ok = ok && createPipeLayout({tex1Layout_}, {{VK_SHADER_STAGE_FRAGMENT_BIT, 0, sizeof(CompositePushConstants)}}, edgeGradLayout_);
    edgeGradPipe_ = createGraphicsPipeline(ctx_.device, presentRenderPass_, edgeGradLayout_, fullVert, edgeGradFrag,
                                           VK_PRIMITIVE_TOPOLOGY_TRIANGLE_LIST, blendStandardAlpha());

    ok = ok && createPipeLayout({tex1Layout_}, {{VK_SHADER_STAGE_FRAGMENT_BIT, 0, sizeof(DepthScrimPushConstants)}}, depthScrimLayout_);
    depthScrimPipe_ = createGraphicsPipeline(ctx_.device, presentRenderPass_, depthScrimLayout_, fullVert, scrimFrag,
                                             VK_PRIMITIVE_TOPOLOGY_TRIANGLE_LIST, blendStandardAlpha());

    ok = ok && createPipeLayout({tex3Layout_}, {{VK_SHADER_STAGE_VERTEX_BIT | VK_SHADER_STAGE_FRAGMENT_BIT, 0, sizeof(ClockPushConstants)}}, clockLayout_);
    clockPipe_ = createGraphicsPipeline(ctx_.device, presentRenderPass_, clockLayout_, clkVert, clkFrag,
                                        VK_PRIMITIVE_TOPOLOGY_TRIANGLE_STRIP, blendStandardAlpha());

    ok = ok && createPipeLayout({tex2Layout_, ssboLayout_}, {{VK_SHADER_STAGE_VERTEX_BIT | VK_SHADER_STAGE_FRAGMENT_BIT, 0, sizeof(GlassPushConstants)}}, glassLayout_);
    glassPipe_ = createGraphicsPipeline(ctx_.device, presentRenderPass_, glassLayout_, glassVert, glassFrag,
                                        VK_PRIMITIVE_TOPOLOGY_TRIANGLE_STRIP, blendStandardAlpha());

    VkShaderModule mods[] = {
        fullVert, skyFrag, cloudVert, cloudFrag, moonVert, moonFrag,
        sprVert, sprFrag, blurComp, lumComp, compFrag, edgeGradFrag, scrimFrag, clkVert, clkFrag, glassVert, glassFrag,
    };
    for (auto m : mods) {
        if (m) vkDestroyShaderModule(ctx_.device, m, nullptr);
    }

    return ok && skyPipe_ && cloudPipe_ && moonPipe_ && spriteAlphaPipe_ && spriteAddPipe_ &&
           blurCompPipe_ && lumCompPipe_ && compositePipe_ && edgeGradPipe_ && depthScrimPipe_ && clockPipe_ && glassPipe_;
}

bool WeatherRenderer::createFrameSyncObjects() {
    for (uint32_t i = 0; i < MAX_FRAMES_IN_FLIGHT; ++i) {
        auto& f = frames_[i];
        VkCommandPoolCreateInfo pci{};
        pci.sType = VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO;
        pci.flags = VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT;
        pci.queueFamilyIndex = ctx_.queueFamilyIndex;
        if (vkCreateCommandPool(ctx_.device, &pci, nullptr, &f.cmdPool) != VK_SUCCESS) return false;

        VkCommandBufferAllocateInfo cbi{};
        cbi.sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO;
        cbi.commandPool = f.cmdPool;
        cbi.level = VK_COMMAND_BUFFER_LEVEL_PRIMARY;
        cbi.commandBufferCount = 1;
        if (vkAllocateCommandBuffers(ctx_.device, &cbi, &f.cmdBuf) != VK_SUCCESS) return false;

        VkSemaphoreCreateInfo sci{};
        sci.sType = VK_STRUCTURE_TYPE_SEMAPHORE_CREATE_INFO;
        if (vkCreateSemaphore(ctx_.device, &sci, nullptr, &f.imageAvail) != VK_SUCCESS) return false;
        if (vkCreateSemaphore(ctx_.device, &sci, nullptr, &f.renderDone) != VK_SUCCESS) return false;

        VkFenceCreateInfo fci{};
        fci.sType = VK_STRUCTURE_TYPE_FENCE_CREATE_INFO;
        fci.flags = VK_FENCE_CREATE_SIGNALED_BIT;
        if (vkCreateFence(ctx_.device, &fci, nullptr, &f.inFlight) != VK_SUCCESS) return false;

        constexpr VkMemoryPropertyFlags hostVis =
            VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT;

        if (!ctx_.createBuffer(sizeof(CloudDrawData) * MAX_CLOUDS, VK_BUFFER_USAGE_STORAGE_BUFFER_BIT, hostVis, f.cloudBuf, true))
            return false;
        if (!ctx_.createBuffer(sizeof(SpriteInstance) * MAX_SPRITES, VK_BUFFER_USAGE_STORAGE_BUFFER_BIT, hostVis, f.spriteBuf, true))
            return false;
        if (!ctx_.createBuffer(sizeof(GlassSurface) * MAX_GLASS_SURFACES, VK_BUFFER_USAGE_STORAGE_BUFFER_BIT, hostVis, f.glassBuf, true))
            return false;
        if (!ctx_.createBuffer(sizeof(Vec4), VK_BUFFER_USAGE_STORAGE_BUFFER_BIT, hostVis, f.lumBuf, true))
            return false;
        static_cast<Vec4*>(f.lumBuf.mapped)[0] = {0.45f, 0.45f, 0.0f, 0.0f};

        f.cloudSsboSet = allocSet(ssboLayout_);
        f.spriteSsboSet = allocSet(ssboLayout_);
        f.glassSsboSet = allocSet(ssboLayout_);
        f.lumCompSet = allocSet(lumCompLayout_);

        writeSsboSet(f.cloudSsboSet, f.cloudBuf.buffer, f.cloudBuf.size);
        writeSsboSet(f.spriteSsboSet, f.spriteBuf.buffer, f.spriteBuf.size);
        writeSsboSet(f.glassSsboSet, f.glassBuf.buffer, f.glassBuf.size);
    }
    return true;
}

bool WeatherRenderer::createSizeDependentResources(uint32_t w, uint32_t h) {
    if (w == 0 || h == 0) return false;
    width_ = w;
    height_ = h;
    blurW_ = std::max(64u, w / 4u);
    blurH_ = std::max(64u, h / 4u);

    if (!ctx_.createImage(width_, height_, 1, VK_FORMAT_R8G8B8A8_UNORM,
                          VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT | VK_IMAGE_USAGE_SAMPLED_BIT, sceneImg_)) {
        return false;
    }
    if (!ctx_.createImage(blurW_, blurH_, 1, VK_FORMAT_R8G8B8A8_UNORM,
                          VK_IMAGE_USAGE_STORAGE_BIT | VK_IMAGE_USAGE_SAMPLED_BIT, blurImgA_)) {
        return false;
    }
    if (!ctx_.createImage(blurW_, blurH_, 1, VK_FORMAT_R8G8B8A8_UNORM,
                          VK_IMAGE_USAGE_STORAGE_BIT | VK_IMAGE_USAGE_SAMPLED_BIT, blurImgB_)) {
        return false;
    }

    // Scene framebuffer
    {
        VkFramebufferCreateInfo fbi{};
        fbi.sType = VK_STRUCTURE_TYPE_FRAMEBUFFER_CREATE_INFO;
        fbi.renderPass = sceneRenderPass_;
        fbi.attachmentCount = 1;
        fbi.pAttachments = &sceneImg_.view;
        fbi.width = width_;
        fbi.height = height_;
        fbi.layers = 1;
        if (vkCreateFramebuffer(ctx_.device, &fbi, nullptr, &sceneFb_) != VK_SUCCESS) return false;
    }

    // Swapchain framebuffers
    swapchainFbs_.resize(ctx_.swapchainViews.size(), VK_NULL_HANDLE);
    for (size_t i = 0; i < ctx_.swapchainViews.size(); ++i) {
        VkFramebufferCreateInfo fbi{};
        fbi.sType = VK_STRUCTURE_TYPE_FRAMEBUFFER_CREATE_INFO;
        fbi.renderPass = presentRenderPass_;
        fbi.attachmentCount = 1;
        fbi.pAttachments = &ctx_.swapchainViews[i];
        fbi.width = ctx_.swapchainExtent.width;
        fbi.height = ctx_.swapchainExtent.height;
        fbi.layers = 1;
        if (vkCreateFramebuffer(ctx_.device, &fbi, nullptr, &swapchainFbs_[i]) != VK_SUCCESS) return false;
    }

    updateResizeDescriptors();
    return true;
}

void WeatherRenderer::destroySizeDependentResources() {
    for (auto fb : swapchainFbs_) {
        if (fb) vkDestroyFramebuffer(ctx_.device, fb, nullptr);
    }
    swapchainFbs_.clear();
    if (sceneFb_) {
        vkDestroyFramebuffer(ctx_.device, sceneFb_, nullptr);
        sceneFb_ = VK_NULL_HANDLE;
    }
    ctx_.destroyImage(sceneImg_);
    ctx_.destroyImage(blurImgA_);
    ctx_.destroyImage(blurImgB_);
}

void WeatherRenderer::updateResizeDescriptors() {
    writeBlurCompSet(blurSetH1_, sceneImg_.view, ctx_.linearClamp, blurImgA_.view);
    writeBlurCompSet(blurSetV1_, blurImgA_.view, ctx_.linearClamp, blurImgB_.view);
    writeBlurCompSet(blurSetH2_, blurImgB_.view, ctx_.linearClamp, blurImgA_.view);
    writeBlurCompSet(blurSetV2_, blurImgA_.view, ctx_.linearClamp, blurImgB_.view);
    writeTex2Set(presentTexSet_, sceneImg_.view, ctx_.linearClamp, blurImgB_.view, ctx_.linearClamp);
    writeTex1Set(depthScrimTexSet_, blurImgB_.view, ctx_.linearClamp);
    for (uint32_t i = 0; i < MAX_TEXT_LAYERS; ++i) {
        if (textMaskImg_[i].view != VK_NULL_HANDLE && textMaskSet_[i] != VK_NULL_HANDLE) {
            writeTex3Set(textMaskSet_[i], sceneImg_.view, ctx_.linearClamp,
                         blurImgB_.view, ctx_.linearClamp, textMaskImg_[i].view, ctx_.linearClamp);
        }
    }
    for (uint32_t i = 0; i < MAX_FRAMES_IN_FLIGHT; ++i) {
        writeLumCompSet(frames_[i].lumCompSet, blurImgB_.view, ctx_.linearClamp,
                        frames_[i].lumBuf.buffer, frames_[i].lumBuf.size);
    }
}

VkDescriptorSet WeatherRenderer::allocSet(VkDescriptorSetLayout layout) {
    VkDescriptorSetAllocateInfo ai{};
    ai.sType = VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO;
    ai.descriptorPool = descPool_;
    ai.descriptorSetCount = 1;
    ai.pSetLayouts = &layout;
    VkDescriptorSet set = VK_NULL_HANDLE;
    if (vkAllocateDescriptorSets(ctx_.device, &ai, &set) != VK_SUCCESS) {
        LOGE("vkAllocateDescriptorSets failed");
        return VK_NULL_HANDLE;
    }
    return set;
}

void WeatherRenderer::writeTex1Set(VkDescriptorSet set, VkImageView view, VkSampler sampler) {
    VkDescriptorImageInfo ii{sampler, view, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL};
    VkWriteDescriptorSet w{};
    w.sType = VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET;
    w.dstSet = set;
    w.dstBinding = 0;
    w.descriptorCount = 1;
    w.descriptorType = VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER;
    w.pImageInfo = &ii;
    vkUpdateDescriptorSets(ctx_.device, 1, &w, 0, nullptr);
}

void WeatherRenderer::writeTex2Set(VkDescriptorSet set, VkImageView view0, VkSampler samp0, VkImageView view1, VkSampler samp1) {
    VkDescriptorImageInfo ii0{samp0, view0, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL};
    VkDescriptorImageInfo ii1{samp1, view1, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL};
    VkWriteDescriptorSet ws[2]{};
    ws[0].sType = VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET;
    ws[0].dstSet = set;
    ws[0].dstBinding = 0;
    ws[0].descriptorCount = 1;
    ws[0].descriptorType = VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER;
    ws[0].pImageInfo = &ii0;
    ws[1].sType = VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET;
    ws[1].dstSet = set;
    ws[1].dstBinding = 1;
    ws[1].descriptorCount = 1;
    ws[1].descriptorType = VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER;
    ws[1].pImageInfo = &ii1;
    vkUpdateDescriptorSets(ctx_.device, 2, ws, 0, nullptr);
}

void WeatherRenderer::writeTex3Set(VkDescriptorSet set, VkImageView view0, VkSampler samp0,
                                   VkImageView view1, VkSampler samp1, VkImageView view2, VkSampler samp2) {
    VkDescriptorImageInfo ii0{samp0, view0, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL};
    VkDescriptorImageInfo ii1{samp1, view1, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL};
    VkDescriptorImageInfo ii2{samp2, view2, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL};
    VkWriteDescriptorSet ws[3]{};
    ws[0].sType = VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET;
    ws[0].dstSet = set; ws[0].dstBinding = 0; ws[0].descriptorCount = 1;
    ws[0].descriptorType = VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER; ws[0].pImageInfo = &ii0;
    ws[1].sType = VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET;
    ws[1].dstSet = set; ws[1].dstBinding = 1; ws[1].descriptorCount = 1;
    ws[1].descriptorType = VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER; ws[1].pImageInfo = &ii1;
    ws[2].sType = VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET;
    ws[2].dstSet = set; ws[2].dstBinding = 2; ws[2].descriptorCount = 1;
    ws[2].descriptorType = VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER; ws[2].pImageInfo = &ii2;
    vkUpdateDescriptorSets(ctx_.device, 3, ws, 0, nullptr);
}

void WeatherRenderer::writeSsboSet(VkDescriptorSet set, VkBuffer buf, VkDeviceSize size) {
    VkDescriptorBufferInfo bi{buf, 0, size};
    VkWriteDescriptorSet w{};
    w.sType = VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET;
    w.dstSet = set;
    w.dstBinding = 0;
    w.descriptorCount = 1;
    w.descriptorType = VK_DESCRIPTOR_TYPE_STORAGE_BUFFER;
    w.pBufferInfo = &bi;
    vkUpdateDescriptorSets(ctx_.device, 1, &w, 0, nullptr);
}

void WeatherRenderer::writeBlurCompSet(VkDescriptorSet set, VkImageView srcView, VkSampler samp, VkImageView dstImgView) {
    VkDescriptorImageInfo srcInfo{samp, srcView, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL};
    VkDescriptorImageInfo dstInfo{VK_NULL_HANDLE, dstImgView, VK_IMAGE_LAYOUT_GENERAL};
    VkWriteDescriptorSet ws[2]{};
    ws[0].sType = VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET;
    ws[0].dstSet = set;
    ws[0].dstBinding = 0;
    ws[0].descriptorCount = 1;
    ws[0].descriptorType = VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER;
    ws[0].pImageInfo = &srcInfo;
    ws[1].sType = VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET;
    ws[1].dstSet = set;
    ws[1].dstBinding = 1;
    ws[1].descriptorCount = 1;
    ws[1].descriptorType = VK_DESCRIPTOR_TYPE_STORAGE_IMAGE;
    ws[1].pImageInfo = &dstInfo;
    vkUpdateDescriptorSets(ctx_.device, 2, ws, 0, nullptr);
}

void WeatherRenderer::writeLumCompSet(VkDescriptorSet set, VkImageView blurView, VkSampler samp, VkBuffer outBuf, VkDeviceSize size) {
    VkDescriptorImageInfo ii{samp, blurView, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL};
    VkDescriptorBufferInfo bi{outBuf, 0, size};
    VkWriteDescriptorSet ws[2]{};
    ws[0].sType = VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET;
    ws[0].dstSet = set;
    ws[0].dstBinding = 0;
    ws[0].descriptorCount = 1;
    ws[0].descriptorType = VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER;
    ws[0].pImageInfo = &ii;
    ws[1].sType = VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET;
    ws[1].dstSet = set;
    ws[1].dstBinding = 1;
    ws[1].descriptorCount = 1;
    ws[1].descriptorType = VK_DESCRIPTOR_TYPE_STORAGE_BUFFER;
    ws[1].pBufferInfo = &bi;
    vkUpdateDescriptorSets(ctx_.device, 2, ws, 0, nullptr);
}

WeatherRenderer::TextureEntry WeatherRenderer::loadTexture(const AssetDecodeFn& decoder, const std::string& path, bool repeatX) {
    TextureEntry entry;
    DecodedImage imgData;
    if (!decoder || !decoder(path, imgData)) {
        LOGW("Missing texture asset: %s", path.c_str());
        return entry;
    }
    entry.aspect = static_cast<float>(imgData.width) / std::max(1.0f, static_cast<float>(imgData.height));
    if (!ctx_.uploadTextureRgba(imgData.rgba.data(), imgData.width, imgData.height, true, entry.img)) {
        LOGE("Failed uploading texture: %s", path.c_str());
        return entry;
    }
    entry.descSet = allocSet(tex1Layout_);
    writeTex1Set(entry.descSet, entry.img.view, repeatX ? ctx_.linearMipRepeatX : ctx_.linearMipClamp);
    return entry;
}

void WeatherRenderer::loadCloudGroup(const AssetDecodeFn& decoder, const std::string& prefix, int count,
                                     std::vector<CloudPair>& out, bool repeatX) {
    char buf[160];
    for (int i = 0; i < count; ++i) {
        std::snprintf(buf, sizeof(buf), "weather/clouds/%s_%03d_POS.png", prefix.c_str(), i);
        DecodedImage posImg;
        if (!decoder || !decoder(buf, posImg)) continue;

        std::snprintf(buf, sizeof(buf), "weather/clouds/%s_%03d_NEG.png", prefix.c_str(), i);
        DecodedImage negImg;
        if (!decoder(buf, negImg)) continue;

        CloudPair cp;
        cp.aspect = static_cast<float>(posImg.width) / std::max(1.0f, static_cast<float>(posImg.height));
        if (!ctx_.uploadTextureRgba(posImg.rgba.data(), posImg.width, posImg.height, true, cp.pos)) continue;
        if (!ctx_.uploadTextureRgba(negImg.rgba.data(), negImg.width, negImg.height, true, cp.neg)) {
            ctx_.destroyImage(cp.pos);
            continue;
        }
        VkSampler samp = repeatX ? ctx_.linearMipRepeatX : ctx_.linearMipClamp;
        cp.descSet = allocSet(tex2Layout_);
        writeTex2Set(cp.descSet, cp.pos.view, samp, cp.neg.view, samp);
        out.push_back(cp);
    }
}

bool WeatherRenderer::loadAllTextures(const AssetDecodeFn& decoder) {
    loadCloudGroup(decoder, "Cumulus_SingleL", 5, cumulusL_);
    loadCloudGroup(decoder, "Cumulus_SingleM", 5, cumulusM_);
    loadCloudGroup(decoder, "Cirrostratus_SingleL", 4, cirroL_);
    loadCloudGroup(decoder, "Cirrostratus_SingleS", 3, cirroS_);
    loadCloudGroup(decoder, "Stratus_Blanket", 2, stratusBlanket_, true);
    loadCloudGroup(decoder, "Nimbostratus_SingleL", 4, nimboL_);
    loadCloudGroup(decoder, "Altostratus_Blanket", 2, altoBlanket_, true);
    loadCloudGroup(decoder, "Altostratus_SingleL", 4, altoL_);
    loadCloudGroup(decoder, "Altostratus_SingleS", 4, altoS_);
    loadCloudGroup(decoder, "Wispy_Single", 4, wispy_);
    loadCloudGroup(decoder, "Cumulonimbus_BlanketS", 2, cumulonimbusS_, true);
    loadCloudGroup(decoder, "Cirrus_Blanket", 2, cirrusBlanket_, true);
    loadCloudGroup(decoder, "Cirrus_SingleL", 5, cirrusL_);
    loadCloudGroup(decoder, "Cirrus_SingleS", 4, cirrusS_);

    texSunSpike_ = loadTexture(decoder, "weather/sun/LensFlareElement_SpikeBall.png");
    texSunSpikeBlurred_ = loadTexture(decoder, "weather/sun/LensFlareElement_SpikeBallBlurred.png");
    texSunSpikeExBlurred_ = loadTexture(decoder, "weather/sun/LensFlareElement_SpikeBallExBlurred.png");
    texSunRainbow_ = loadTexture(decoder, "weather/sun/LensFlareElement_Rainbow.png");
    texSunRay_ = loadTexture(decoder, "weather/sun/SunRay.png");
    texLensFlare_ = loadTexture(decoder, "weather/sun/LensFlareSheet.png");
    texFringe_ = loadTexture(decoder, "weather/sun/Fringe.png");
    texRain_ = loadTexture(decoder, "weather/rain/Rain_Sheet.png");
    texRainBg_ = loadTexture(decoder, "weather/rain/RainBG_Sheet.png");
    texSnow_ = loadTexture(decoder, "weather/snow/Snow_Sheet.png");
    texSnowBg_ = loadTexture(decoder, "weather/snow/SnowBG_Sheet.png");
    texWind_ = loadTexture(decoder, "weather/wind/Wind_Sheet.png");
    texMoonFull_ = loadTexture(decoder, "weather/sky/moonPhase_14.png");
    texMoonCrescent_ = loadTexture(decoder, "weather/sky/moonPhase_20.png");
    texSpark_ = loadTexture(decoder, "weather/sky/Spark.png");
    texShootingStar_ = loadTexture(decoder, "weather/sky/ShootingStarTexture.png");
    texNebula_ = loadTexture(decoder, "weather/sky/NebulaClouds_Sheet.png");
    return true;
}

void WeatherRenderer::initParticles() {
    cloudParticles_.clear();
    rainDrops_.clear();
    splashes_.clear();
    snowFlakes_.clear();
    stars_.clear();
    meteors_.clear();
    windRibbons_.clear();
    dustMotes_.clear();
    embers_.clear();

    // 18 overlapping stratified clouds spanning upper ~42% canopy evenly
    for (int i = 0; i < 18; ++i) {
        int layer = i % 3;
        int slot = i / 3;
        float baseX = -0.65f + (slot / 5.0f) * 2.30f;
        float x = baseX + (rand01() - 0.5f) * 0.24f;
        float y = (layer == 0) ? (0.05f + rand01() * 0.22f)
                : (layer == 1) ? (0.07f + rand01() * 0.26f)
                               : (0.11f + rand01() * 0.25f);
        float spd = (layer == 0) ? (0.0018f + rand01() * 0.0014f)
                  : (layer == 1) ? (0.0032f + rand01() * 0.0018f)
                                 : (0.0046f + rand01() * 0.0022f);
        float sz = (layer == 0) ? (1.08f + rand01() * 0.40f)
                 : (layer == 1) ? (0.90f + rand01() * 0.46f)
                                : (0.78f + rand01() * 0.40f);
        cloudParticles_.push_back({x, y, spd, sz, i, 0.68f + rand01() * 0.24f, rand01() * 100.0f, layer});
    }

    // Rain: 460 fine brisk streaks (unified L->R drift)
    for (int i = 0; i < 300; ++i) {
        rainDrops_.push_back({rand01() * 1.3f - 0.15f, rand01(), 1.45f + rand01() * 0.70f,
                              0.028f + rand01() * 0.022f, randInt(4), 0.20f + rand01() * 0.14f, true});
    }
    for (int i = 0; i < 160; ++i) {
        rainDrops_.push_back({rand01() * 1.3f - 0.15f, rand01(), 1.95f + rand01() * 0.90f,
                              0.042f + rand01() * 0.026f, randInt(4), 0.44f + rand01() * 0.24f, false});
    }
    for (int i = 0; i < 90; ++i) {
        splashes_.push_back({false, 0.0f, 0.0f, 0.0f, 0.0f, 0.0f, 0.3f, 0.006f});
    }

    // Snow: 300 multi-depth flakes
    for (int i = 0; i < 180; ++i) {
        snowFlakes_.push_back({rand01(), rand01(), 0.050f + rand01() * 0.042f, 0.0055f + rand01() * 0.0065f,
                               randInt(8), rand01() * 6.283f, 0.006f + rand01() * 0.008f,
                               rand01() * 6.283f, (rand01() - 0.5f) * 0.6f, true});
    }
    for (int i = 0; i < 95; ++i) {
        snowFlakes_.push_back({rand01(), rand01(), 0.10f + rand01() * 0.075f, 0.012f + rand01() * 0.010f,
                               randInt(8), rand01() * 6.283f, 0.008f + rand01() * 0.010f,
                               rand01() * 6.283f, (rand01() - 0.5f) * 0.9f, false});
    }
    for (int i = 0; i < 25; ++i) {
        snowFlakes_.push_back({rand01(), rand01(), 0.14f + rand01() * 0.09f, 0.022f + rand01() * 0.010f,
                               randInt(8), rand01() * 6.283f, 0.010f + rand01() * 0.012f,
                               rand01() * 6.283f, (rand01() - 0.5f) * 0.7f, false});
    }

    // Stars: 420 stars
    for (int i = 0; i < 420; ++i) {
        float sz, ba;
        if (i < 15) {
            sz = 0.010f + rand01() * 0.004f;
            ba = 0.85f + rand01() * 0.15f;
        } else if (i < 60) {
            sz = 0.0060f + rand01() * 0.0035f;
            ba = 0.65f + rand01() * 0.30f;
        } else {
            sz = 0.0024f + rand01() * 0.0034f;
            ba = 0.32f + rand01() * 0.52f;
        }
        stars_.push_back({rand01(), rand01() * 0.98f, sz, rand01() * 6.283f, 0.8f + rand01() * 2.4f, ba, rand01()});
    }
    for (int i = 0; i < 4; ++i) {
        meteors_.push_back({false, 0.0f, 0.0f, 0.0f, 0.0f, 0.0f, 1.0f, 0.3f});
    }

    // Wind ribbons: 12 across far/mid/near planes
    for (int i = 0; i < 12; ++i) {
        int depth = (i < 4) ? 0 : (i < 9) ? 1 : 2;
        WindRibbon wr{0.5f, 0.5f, 2.0f, 0.5f, 2.0f, 15.0f, 0.0f, 0.35f, 0.0f, depth, 1.25f};
        randomizeWindRibbon(wr, true);
        windRibbons_.push_back(wr);
    }

    // Sandstorm dust grains
    for (int i = 0; i < 180; ++i) {
        dustMotes_.push_back({rand01(), rand01(), 0.38f + rand01() * 0.52f,
                              0.004f + rand01() * 0.005f, rand01() * 6.283f, 0.16f + rand01() * 0.14f});
    }
    // Rising Hell/Heaven/Corruption motes
    for (int i = 0; i < 85; ++i) {
        embers_.push_back({rand01(), rand01(), 0.06f + rand01() * 0.16f,
                           0.008f + rand01() * 0.020f, rand01() * 6.283f, 0.35f + rand01() * 0.60f});
    }
}

void WeatherRenderer::randomizeWindRibbon(WindRibbon& wr, bool initial) {
    if (wr.depth == 0) {
        wr.w = 2.00f + rand01() * 0.65f;
        wr.h = wr.w / 3.9f;
        wr.fps = 11.0f + rand01() * 3.0f;
        wr.alpha = 0.26f + rand01() * 0.10f;
        wr.alphaBoost = 1.25f;
        wr.x = 0.30f + rand01() * 0.40f;
        wr.y = 0.14f + rand01() * 0.64f;
        wr.rot = (rand01() - 0.5f) * 0.12f;
    } else if (wr.depth == 1) {
        wr.w = 1.55f + rand01() * 0.60f;
        wr.h = wr.w / 4.3f;
        wr.fps = 15.0f + rand01() * 4.0f;
        wr.alpha = 0.42f + rand01() * 0.16f;
        wr.alphaBoost = 1.35f;
        wr.x = 0.28f + rand01() * 0.44f;
        wr.y = 0.12f + rand01() * 0.68f;
        wr.rot = (rand01() - 0.5f) * 0.14f;
    } else {
        wr.w = 2.40f + rand01() * 0.75f;
        wr.h = wr.w / 3.4f;
        wr.fps = 21.0f + rand01() * 5.0f;
        wr.alpha = 0.32f + rand01() * 0.14f;
        wr.alphaBoost = 1.25f;
        wr.x = 0.25f + rand01() * 0.50f;
        wr.y = 0.18f + rand01() * 0.66f;
        wr.rot = (rand01() - 0.5f) * 0.16f;
    }
    if (initial) {
        wr.progress = 2.0f + rand01() * 34.0f;
        wr.cooldown = (rand01() < 0.25f) ? (rand01() * 0.6f) : 0.0f;
    } else {
        wr.progress = 2.0f;
        wr.cooldown = 0.20f + rand01() * 0.90f;
    }
}

float WeatherRenderer::resolveTargetSolarDeg(const WeatherSnapshot& ws) const {
    if (!std::isnan(ws.solarElevationOverride)) {
        float u = ws.solarElevationOverride;
        while (u >= 270.0f) u -= 360.0f;
        while (u < -90.0f) u += 360.0f;
        return u;
    }
    std::string gt = toLowerAscii(ws.gameTime);
    if (containsSub(gt, "night")) {
        return 232.0f; // -52 deg PM (deep night)
    } else if (containsSub(gt, "dawn") || containsSub(gt, "sunrise")) {
        return 3.0f; // +3 deg AM
    } else if (containsSub(gt, "dusk") || containsSub(gt, "sunset")) {
        return 178.0f; // +2 deg PM
    } else {
        return 56.0f; // +56 deg AM
    }
}

void WeatherRenderer::queueSprite(const TextureEntry& tex, float cx, float cy, float w, float h, float rot,
                                  float u0, float v0, float uw, float vh,
                                  float r, float g, float b, float a,
                                  bool additive, bool useLumaAsAlpha, float alphaBoost) {
    float effA = a * elementAlpha_;
    if (!tex.valid() || effA <= 0.004f || spriteDataList_.size() >= MAX_SPRITES) return;
    uint32_t idx = static_cast<uint32_t>(spriteDataList_.size());
    spriteDataList_.push_back({
        {cx, cy, w, h},
        {u0, v0, uw, vh},
        {r, g, b, effA},
        {rot, 0.0f, useLumaAsAlpha ? 1.0f : 0.0f, alphaBoost},
    });
    if (!spriteBatches_.empty() &&
        spriteBatches_.back().texSet == tex.descSet &&
        spriteBatches_.back().additive == additive) {
        spriteBatches_.back().count++;
    } else {
        spriteBatches_.push_back({tex.descSet, additive, idx, 1});
    }
}

void WeatherRenderer::queueCloud(const CloudPair& pair, float cx, float cy, float w, float h,
                                 float ambR, float ambG, float ambB,
                                 float sunR, float sunG, float sunB,
                                 float fillR, float fillG, float fillB,
                                 float rimR, float rimG, float rimB,
                                 float dirX, float dirY, float dirZ,
                                 float tintR, float tintG, float tintB, float tintA,
                                 float brightness, float useLighting, float glitchMode, float seed,
                                 float tileX, float scrollX,
                                 float thinCloud,
                                 float scrX, float scrY, float scrGlow) {
    float effA = tintA * elementAlpha_;
    if (pair.descSet == VK_NULL_HANDLE || effA <= 0.004f || cloudDataList_.size() >= MAX_CLOUDS) return;
    uint32_t idx = static_cast<uint32_t>(cloudDataList_.size());
    cloudDataList_.push_back({
        {cx, cy, w, h},
        {static_cast<float>(width_), static_cast<float>(height_), timeSec_, seed},
        {tileX, scrollX, thinCloud, scrGlow},
        {ambR, ambG, ambB, brightness},
        {sunR, sunG, sunB, useLighting},
        {fillR, fillG, fillB, glitchMode},
        {rimR, rimG, rimB, 0.0f},
        {dirX, dirY, dirZ, 0.0f},
        {tintR, tintG, tintB, effA},
        {scrX, scrY, 0.0f, 0.0f},
    });
    cloudCmdList_.push_back({pair.descSet, idx});
}

void WeatherRenderer::queueMoon(float xFrac, float yFrac, float sizeWFrac, float brightenDarks,
                                float tr, float tg, float tb, const TextureEntry& tex, float alpha) {
    float effA = alpha * elementAlpha_;
    if (!tex.valid() || effA <= 0.004f) return;
    float sz = width_ * sizeWFrac;
    MoonDrawCmd cmd{};
    cmd.texSet = tex.descSet;
    cmd.pc.centerSize = {width_ * xFrac, height_ * yFrac, sz, sz};
    cmd.pc.res_rot_brighten = {static_cast<float>(width_), static_cast<float>(height_), 0.0f, brightenDarks};
    cmd.pc.tint = {tr, tg, tb, effA};
    moonCmdList_.push_back(cmd);
}

void WeatherRenderer::buildSunRig(bool isGolden, bool isPM, float elev, float intensity,
                                  float unwrappedDeg, bool pinnedPos) {
    float sx, sy;
    float sr = 1.0f, sg = 0.99f, sb = 0.96f;
    float dayT = std::clamp(unwrappedDeg / 180.0f, 0.0f, 1.0f);
    if (pinnedPos) {
        sx = width_ * 0.28f;
        sy = height_ * (isGolden ? 0.070f : 0.055f);
        sg = 0.98f;
        sb = 0.90f;
    } else {
        sx = width_ * lerpF(-0.12f, 1.12f, dayT);
        sy = height_ * (0.34f - 0.285f * std::sin(dayT * PI_F));
        float warmth = smoothstepF(22.0f, 2.0f, elev);
        sg = lerpF(0.99f, isPM ? 0.74f : 0.86f, warmth);
        sb = lerpF(0.96f, isPM ? 0.56f : 0.64f, warmth);
    }

    // Optical axis from sun through screen center drives rotating rainbow, rays, and lens flare
    float ocx = width_ * 0.50f;
    float ocy = height_ * 0.45f;
    float dx = ocx - sx;
    float dy = ocy - sy;
    float dist = std::max(1.0f, std::hypot(dx, dy));
    float ux = dx / dist;
    float uy = dy / dist;
    float axisAng = std::atan2(dy, dx);
    float baseRayAng = std::atan2(-dx, dy);

    if (texSunSpikeExBlurred_.valid()) {
        queueSprite(texSunSpikeExBlurred_, sx, sy, width_ * 2.60f, width_ * 2.60f, 0.0f,
                    0, 0, 1, 1, sr, sg, sb, 0.78f * intensity, false);
    }
    if (texSunRainbow_.valid()) {
        float rx = sx + ux * width_ * 0.22f;
        float ry = sy + uy * width_ * 0.22f;
        float rainbowRot = axisAng - PI_F * 0.5f;
        queueSprite(texSunRainbow_, rx, ry, width_ * 1.42f, width_ * 1.42f, rainbowRot,
                    0, 0, 1, 1, 1.0f, 1.0f, 1.0f, 0.44f * intensity, false);
    }

    // Anchor pointed SunRay.png tip (v=0) cleanly inside sun core, fanning along optical axis
    const float rayW = width_ * 0.22f;
    const float rayH = height_ * 0.90f;
    const float rayOffsets[5] = {-0.44f, -0.21f, 0.0f, 0.21f, 0.44f};
    for (int i = 0; i < 5; ++i) {
        float ang = baseRayAng + rayOffsets[i] + std::sin(timeSec_ * 0.14f + i * 1.3f) * 0.02f;
        float rcx = sx - std::sin(ang) * (rayH * 0.46f);
        float rcy = sy + std::cos(ang) * (rayH * 0.46f);
        queueSprite(texSunRay_, rcx, rcy, rayW, rayH, ang,
                    0, 0, 1, 1, sr, sg, sb, 0.38f * intensity, false);
    }

    if (texSunSpikeBlurred_.valid()) {
        queueSprite(texSunSpikeBlurred_, sx, sy, width_ * 1.95f, width_ * 1.95f, 0.0f,
                    0, 0, 1, 1, sr, sg, sb, 0.85f * intensity, false);
    }
    float spikeRot = (dayT - 0.5f) * 0.75f + std::sin(timeSec_ * 0.35f) * 0.14f;
    queueSprite(texSunSpike_, sx, sy, width_ * 1.45f, width_ * 1.45f, spikeRot,
                0, 0, 1, 1, sr, sg, sb, 0.96f * intensity, false);

    // LensFlareSheet.png is 560x276 = true 4x3 grid (140x92 per cell, aspect 1.5217)
    float flareMul = pinnedPos ? intensity : (intensity * smoothstepF(0.0f, 14.0f, elev));
    if (flareMul > 0.01f && texLensFlare_.valid()) {
        const float cellU = 0.25f;
        const float cellV = 1.0f / 3.0f;
        const float uPad = 2.0f / 560.0f;
        const float vPad = 2.0f / 276.0f;
        const float aspect = 140.0f / 92.0f;

        const float gDist[5] = {0.34f, 0.64f, 0.96f, 1.30f, 1.62f};
        const int gCol[5]    = {0, 1, 2, 0, 3};
        const int gRow[5]    = {0, 0, 0, 1, 0};
        const float gH[5]    = {0.095f, 0.125f, 0.110f, 0.135f, 0.085f};
        const float gA[5]    = {0.22f, 0.24f, 0.20f, 0.22f, 0.16f};

        for (int i = 0; i < 5; ++i) {
            float t = gDist[i];
            float gx = sx + dx * t;
            float gy = sy + dy * t;
            float gh = width_ * gH[i];
            float gw = gh * aspect;
            int col = gCol[i];
            int row = gRow[i];
            float u0 = col * cellU + uPad;
            float v0 = row * cellV + vPad;
            float uw = cellU - 2.0f * uPad;
            float vh = cellV - 2.0f * vPad;
            float gRot = (col == 0 && row == 1) ? (axisAng + 2.15f) : axisAng;
            queueSprite(texLensFlare_, gx, gy, gw, gh, gRot,
                        u0, v0, uw, vh,
                        sr, sg, sb, gA[i] * flareMul, false);
        }
    }
}

void WeatherRenderer::buildRainMistShafts(float alpha) {
    const float shafts[3] = {0.24f, 0.52f, 0.78f};
    for (float s : shafts) {
        queueSprite(texSunRay_, width_ * s, height_ * 0.42f, width_ * 0.34f, height_ * 0.95f, -0.22f,
                    0, 0, 1, 1, 0.76f, 0.82f, 0.90f, alpha, false);
    }
}

void WeatherRenderer::buildCloudBlanket(const std::vector<CloudPair>& list, float yFrac, float hFrac, float speed, float ta,
                                        const float shd[3], const float mid[3], const float sun[3], const float rim[3],
                                        float dirX, float dirY, float dirZ, float thinCloud) {
    if (list.empty()) return;
    queueCloud(list[0], width_ * 0.5f, height_ * yFrac, width_ * 1.15f, height_ * hFrac,
               shd[0], shd[1], shd[2], sun[0], sun[1], sun[2], mid[0], mid[1], mid[2], rim[0], rim[1], rim[2],
               dirX, dirY, dirZ, 1.0f, 1.0f, 1.0f, ta, 0.92f, 1.0f, 0.0f, 1.0f,
               1.5f, std::fmod(timeSec_ * speed * 0.55f, 1.0f), thinCloud, 0.50f, 0.08f, 0.14f);
}

void WeatherRenderer::buildStormClouds(float dt, bool paused,
                                       const std::vector<CloudPair>& bgList, const std::vector<CloudPair>& fgList,
                                       const float shd[3], const float mid[3], const float sun[3], const float rim[3],
                                       float dirX, float dirY, float dirZ, float thinCloud, float alpha) {
    if (cloudParticles_.empty()) return;
    for (int i = 0; i < 6; ++i) {
        auto& p = cloudParticles_[(i * 3) % cloudParticles_.size()];
        if (!paused) {
            p.xNorm += p.speedNorm * 2.2f * dt;
            if (p.xNorm > 1.85f) p.xNorm = -0.85f;
        }
        const auto& list = (i < 3) ? bgList : fgList;
        if (list.empty()) continue;
        const auto& pair = list[(p.variant + i) % list.size()];
        float w = width_ * (0.86f + (i % 2) * 0.42f);
        float h = w / std::max(0.6f, pair.aspect);
        float y = (0.04f + (i % 3) * 0.10f) * height_;
        queueCloud(pair, p.xNorm * width_, y, w, h,
                   shd[0], shd[1], shd[2], sun[0], sun[1], sun[2], mid[0], mid[1], mid[2], rim[0], rim[1], rim[2],
                   dirX, dirY, dirZ, 1.0f, 1.0f, 1.0f, alpha, 0.96f, 1.0f, 0.0f, p.seed,
                   1.0f, 0.0f, thinCloud, 0.50f, 0.08f, 0.16f);
    }
}

void WeatherRenderer::spawnSplash(float x, float y) {
    int count = 2 + randInt(2);
    int spawned = 0;
    for (auto& sp : splashes_) {
        if (sp.active) continue;
        sp.active = true;
        sp.x = x + (rand01() - 0.5f) * 0.006f;
        sp.y = y;
        sp.vx = (rand01() - 0.5f) * 0.22f;
        sp.vy = -(0.12f + rand01() * 0.14f);
        sp.life = 0.0f;
        sp.maxLife = 0.24f + rand01() * 0.20f;
        sp.size = 0.0055f + rand01() * 0.0035f;
        if (++spawned >= count) break;
    }
}

void WeatherRenderer::buildRain(float dt, bool paused) {
    float slant = -2.0f * (PI_F / 180.0f);
    for (auto& d : rainDrops_) {
        float prevY = d.y;
        if (!paused) {
            d.y += d.speed * dt;
            d.x += d.speed * 0.035f * dt;
            if (!d.isBg && !activeColliders_.empty()) {
                bool hit = false;
                for (const auto& c : activeColliders_) {
                    if (prevY < c.top && d.y >= c.top && d.x >= c.left + 0.015f && d.x <= c.right - 0.015f) {
                        if (rand01() < 0.50f) {
                            spawnSplash(d.x, c.top);
                            d.y = -0.06f;
                            d.x = rand01() * 1.35f - 0.25f;
                            hit = true;
                            break;
                        }
                    }
                }
                if (hit) continue;
            }
            if (d.y > 1.14f) {
                d.y = -0.10f;
                d.x = rand01() * 1.35f - 0.25f;
            }
        }
        const auto& tex = d.isBg ? texRainBg_ : texRain_;
        float w = width_ * (d.isBg ? 0.0032f : 0.0052f);
        float h = height_ * d.len;
        queueSprite(tex, d.x * width_, d.y * height_, w, h, slant,
                    d.col * 0.25f, 0.0f, 0.25f, 1.0f,
                    0.88f, 0.92f, 0.98f, d.alpha, false);
    }

    if (texSpark_.valid()) {
        for (auto& sp : splashes_) {
            if (!sp.active) continue;
            if (!paused) {
                sp.life += dt;
                sp.vy += 1.25f * dt;
                sp.x += sp.vx * dt;
                sp.y += sp.vy * dt;
                if (sp.life >= sp.maxLife) {
                    sp.active = false;
                    continue;
                }
            }
            float u = std::clamp(sp.life / sp.maxLife, 0.0f, 1.0f);
            float sz = width_ * sp.size;
            queueSprite(texSpark_, sp.x * width_, sp.y * height_, sz, sz, 0.0f,
                        0, 0, 1, 1, 0.90f, 0.94f, 1.0f, (1.0f - u) * 0.72f, false);
        }
    }
}

void WeatherRenderer::buildSnow(float dt, bool paused) {
    for (auto& f : snowFlakes_) {
        if (!paused) {
            f.y += f.speed * dt;
            f.x += f.speed * 0.16f * dt;
            f.rot += f.rotSpd * dt;
            if (f.y > 1.06f) {
                f.y = -0.06f;
                f.x = rand01() * 1.25f - 0.20f;
            } else if (f.x > 1.08f) {
                f.x = -0.08f;
            }
        }
        float swayX = std::sin(timeSec_ * 0.65f + f.phase) * f.sway;
        const auto& tex = f.isBg ? texSnowBg_ : texSnow_;
        float sz = width_ * f.size;
        int col = f.cell % 4;
        int row = f.cell / 4;
        bool isNear = f.size >= 0.022f;
        float a = isNear ? 0.44f : (f.isBg ? 0.48f : 0.78f);
        queueSprite(tex, (f.x + swayX) * width_, f.y * height_, sz, sz, f.rot,
                    col * 0.25f, row * 0.5f, 0.25f, 0.5f,
                    0.96f, 0.98f, 1.0f, a, false);
    }
}

void WeatherRenderer::buildSkyCloudRegime(float dt, bool paused, float alphaMul, float nightFactor,
                                          float twilightFactor, bool isPM, float speedMul, float curSolarDeg) {
    float dayT = std::clamp(curSolarDeg / 180.0f, 0.0f, 1.0f);
    float sunScrX = lerpF(-0.12f, 1.12f, dayT);
    float sunScrY = 0.34f - 0.285f * std::sin(dayT * PI_F);
    float nightU = (curSolarDeg >= 180.0f) ? (curSolarDeg - 180.0f) : (curSolarDeg + 180.0f);
    float nightT = std::clamp(nightU / 180.0f, 0.0f, 1.0f);
    float moonScrX = lerpF(-0.14f, 1.14f, nightT);
    float moonScrY = 0.31f - 0.235f * std::sin(nightT * PI_F);

    float ambR = 0.44f, ambG = 0.53f, ambB = 0.68f;
    float fillR = 0.68f, fillG = 0.74f, fillB = 0.84f;
    float sunR = 0.99f, sunG = 0.99f, sunB = 0.97f;
    float rimR = 1.00f, rimG = 0.99f, rimB = 0.95f;
    float dirX = lerpF(-0.68f, 0.68f, dayT);
    float dirY = lerpF(0.32f, 0.82f, std::sin(dayT * PI_F));
    float dirZ = 0.45f;
    float scrX = sunScrX, scrY = sunScrY, scrGlow = 0.42f;

    if (twilightFactor > 0.001f) {
        if (isPM) {
            ambR = lerpF(ambR, 0.17f, twilightFactor); ambG = lerpF(ambG, 0.16f, twilightFactor); ambB = lerpF(ambB, 0.30f, twilightFactor);
            fillR = lerpF(fillR, 0.41f, twilightFactor); fillG = lerpF(fillG, 0.31f, twilightFactor); fillB = lerpF(fillB, 0.42f, twilightFactor);
            sunR = lerpF(sunR, 0.92f, twilightFactor); sunG = lerpF(sunG, 0.62f, twilightFactor); sunB = lerpF(sunB, 0.59f, twilightFactor);
            rimR = lerpF(rimR, 1.00f, twilightFactor); rimG = lerpF(rimG, 0.75f, twilightFactor); rimB = lerpF(rimB, 0.64f, twilightFactor);
            dirX = lerpF(dirX, 0.35f, twilightFactor); dirY = lerpF(dirY, -0.78f, twilightFactor); dirZ = lerpF(dirZ, 0.42f, twilightFactor);
            scrX = lerpF(scrX, 0.52f, twilightFactor); scrY = lerpF(scrY, 0.72f, twilightFactor); scrGlow = lerpF(scrGlow, 0.38f, twilightFactor);
        } else {
            ambR = lerpF(ambR, 0.23f, twilightFactor); ambG = lerpF(ambG, 0.31f, twilightFactor); ambB = lerpF(ambB, 0.47f, twilightFactor);
            fillR = lerpF(fillR, 0.55f, twilightFactor); fillG = lerpF(fillG, 0.56f, twilightFactor); fillB = lerpF(fillB, 0.65f, twilightFactor);
            sunR = lerpF(sunR, 0.98f, twilightFactor); sunG = lerpF(sunG, 0.83f, twilightFactor); sunB = lerpF(sunB, 0.50f, twilightFactor);
            rimR = lerpF(rimR, 1.00f, twilightFactor); rimG = lerpF(rimG, 0.92f, twilightFactor); rimB = lerpF(rimB, 0.66f, twilightFactor);
            dirX = lerpF(dirX, -0.35f, twilightFactor); dirY = lerpF(dirY, -0.74f, twilightFactor); dirZ = lerpF(dirZ, 0.45f, twilightFactor);
            scrX = lerpF(scrX, 0.45f, twilightFactor); scrY = lerpF(scrY, 0.72f, twilightFactor); scrGlow = lerpF(scrGlow, 0.36f, twilightFactor);
        }
    }
    if (nightFactor > 0.001f) {
        ambR = lerpF(ambR, 0.09f, nightFactor); ambG = lerpF(ambG, 0.11f, nightFactor); ambB = lerpF(ambB, 0.18f, nightFactor);
        fillR = lerpF(fillR, 0.17f, nightFactor); fillG = lerpF(fillG, 0.21f, nightFactor); fillB = lerpF(fillB, 0.30f, nightFactor);
        sunR = lerpF(sunR, 0.34f, nightFactor); sunG = lerpF(sunG, 0.40f, nightFactor); sunB = lerpF(sunB, 0.54f, nightFactor);
        rimR = lerpF(rimR, 0.48f, nightFactor); rimG = lerpF(rimG, 0.56f, nightFactor); rimB = lerpF(rimB, 0.72f, nightFactor);
        dirX = lerpF(dirX, lerpF(-0.55f, 0.55f, nightT), nightFactor); dirY = lerpF(dirY, 0.72f, nightFactor); dirZ = lerpF(dirZ, 0.42f, nightFactor);
        scrX = lerpF(scrX, moonScrX, nightFactor); scrY = lerpF(scrY, moonScrY, nightFactor); scrGlow = lerpF(scrGlow, 0.32f, nightFactor);
    }

    if (!paused) {
        blanketScroll_ = std::fmod(blanketScroll_ + dt * speedMul, 10000.0f);
        for (auto& p : cloudParticles_) {
            p.xNorm += p.speedNorm * speedMul * dt;
            if (p.xNorm > 1.85f) p.xNorm = -0.85f;
        }
    }

    auto emitBlanket = [&](const std::vector<CloudPair>& list, float yFrac, float hFrac, float speed,
                           float tileX, float alpha, float thinCloud) {
        if (list.empty() || alpha <= 0.008f) return;
        queueCloud(list[0], width_ * 0.5f, height_ * yFrac, width_ * 1.15f, height_ * hFrac,
                   ambR, ambG, ambB, sunR, sunG, sunB, fillR, fillG, fillB, rimR, rimG, rimB,
                   dirX, dirY, dirZ, 1, 1, 1, std::clamp(alpha, 0.0f, 1.0f),
                   0.96f, 1.0f, 0.0f, 1.0f, tileX, std::fmod(blanketScroll_ * speed, 1.0f),
                   thinCloud, scrX, scrY, scrGlow);
    };

    auto emitBand = [&](const std::vector<CloudPair>& list, int startIdx, int count,
                        float yMin, float ySpan, float wMin, float wSpan,
                        float aMin, float aSpan, float wMul, float thinCloud, float brt = 1.0f) {
        if (list.empty() || cloudParticles_.empty() || wMul <= 0.01f) return;
        for (int k = 0; k < count; ++k) {
            const auto& p = cloudParticles_[(startIdx + k) % cloudParticles_.size()];
            const auto& pair = list[(p.variant + k) % list.size()];
            float w = width_ * (wMin + (((k * 37) % 100) / 100.0f) * wSpan);
            float h = w / std::max(0.65f, pair.aspect);
            float y = (yMin + (std::clamp(p.yNorm, 0.0f, 0.40f) / 0.40f) * ySpan) * height_;
            float a = (aMin + (std::clamp(p.alpha - 0.68f, 0.0f, 0.24f) / 0.24f) * aSpan) * wMul * alphaMul;
            if (a <= 0.008f) continue;
            queueCloud(pair, p.xNorm * width_, y, w, h,
                       ambR, ambG, ambB, sunR, sunG, sunB, fillR, fillG, fillB, rimR, rimG, rimB,
                       dirX, dirY, dirZ, 1, 1, 1, std::clamp(a, 0.0f, 1.0f),
                       brt, 1.0f, 0.0f, p.seed, 1.0f, 0.0f,
                       thinCloud, scrX, scrY, scrGlow);
        }
    };

    float wCirrus = regimeWeights_[0];
    float wAlto = regimeWeights_[1];
    float wCumulus = regimeWeights_[2];
    float wClear = regimeWeights_[3];

    if (wCirrus > 0.01f) {
        emitBlanket(cirrusBlanket_, 0.16f, 0.48f, 0.0022f, 1.45f, 0.78f * wCirrus * alphaMul, 0.95f);
        emitBand(!cirroL_.empty() ? cirroL_ : cirrusL_, 0, 3, 0.06f, 0.24f, 1.10f, 0.45f, 0.68f, 0.18f, wCirrus, 0.80f, 1.02f);
        emitBand(cirrusL_, 4, 4, 0.05f, 0.31f, 0.95f, 0.50f, 0.78f, 0.18f, wCirrus, 0.95f, 1.04f);
        emitBand(!cirrusS_.empty() ? cirrusS_ : cirroS_, 10, 3, 0.08f, 0.30f, 0.75f, 0.43f, 0.70f, 0.20f, wCirrus, 0.95f, 1.06f);
    }
    if (wAlto > 0.01f) {
        emitBlanket(altoBlanket_, 0.15f, 0.44f, 0.0026f, 1.50f, 0.76f * wAlto * alphaMul, 0.50f);
        emitBand(altoL_, 2, 4, 0.05f, 0.28f, 0.95f, 0.50f, 0.72f, 0.18f, wAlto, 0.50f, 1.00f);
        emitBand(!altoS_.empty() ? altoS_ : altoL_, 8, 4, 0.07f, 0.29f, 0.85f, 0.45f, 0.70f, 0.20f, wAlto, 0.50f, 1.02f);
    }
    if (wCumulus > 0.01f) {
        emitBlanket(cirrusBlanket_, 0.14f, 0.42f, 0.0019f, 1.40f, 0.34f * wCumulus * alphaMul, 0.95f);
        emitBand(!cirroL_.empty() ? cirroL_ : cumulusL_, 0, 3, 0.05f, 0.22f, 1.05f, 0.32f, 0.54f, 0.16f, wCumulus, 0.80f, 0.98f);
        emitBand(cumulusL_, 4, 4, 0.06f, 0.30f, 0.82f, 0.40f, 0.72f, 0.18f, wCumulus, 0.0f, 1.00f);
        emitBand(!cumulusM_.empty() ? cumulusM_ : cumulusL_, 10, 4, 0.11f, 0.28f, 0.68f, 0.34f, 0.64f, 0.18f, wCumulus, 0.0f, 1.02f);
    }
    if (wClear > 0.01f) {
        emitBand(!cirrusS_.empty() ? cirrusS_ : cirrusL_, 1, 3, 0.08f, 0.22f, 0.75f, 0.30f, 0.34f, 0.12f, wClear, 0.95f, 1.04f);
    }
}

void WeatherRenderer::buildWindRibbons(float dt, bool paused, float r, float g, float b, float aMul) {
    if (!texWind_.valid()) return;
    for (auto& wr : windRibbons_) {
        if (!paused) {
            if (wr.cooldown > 0.0f) {
                wr.cooldown -= dt;
                continue;
            }
            wr.progress += wr.fps * dt;
            if (wr.progress >= 37.0f) {
                randomizeWindRibbon(wr, false);
                continue;
            }
        }
        int frame = std::clamp(static_cast<int>(wr.progress), 2, 36);
        int row = frame / 2;
        int col = frame % 2;
        float w = width_ * wr.w;
        float h = width_ * wr.h;
        queueSprite(texWind_, wr.x * width_, wr.y * height_, w, h, wr.rot,
                    col * 0.5f, row * 0.05f, 0.5f, 0.05f,
                    r, g, b, std::clamp(wr.alpha * aMul, 0.0f, 1.0f),
                    false, false, wr.alphaBoost);
    }
}

void WeatherRenderer::buildSandstormSheets(float dt, bool paused, float nightFactor, float twilightFactor) {
    if (wispy_.empty() || cloudParticles_.empty()) return;
    float dm = lerpF(1.0f, 0.42f, nightFactor);
    float twR = 1.0f + 0.10f * twilightFactor;
    float twG = 1.0f + 0.04f * twilightFactor;
    float twB = 1.0f - 0.08f * twilightFactor;
    for (int i = 0; i < 7; ++i) {
        auto& p = cloudParticles_[i % cloudParticles_.size()];
        if (!paused) {
            p.xNorm += (0.14f + (i % 3) * 0.07f) * dt;
            if (p.xNorm > 1.75f) p.xNorm = -0.75f;
        }
        const auto& pair = wispy_[i % wispy_.size()];
        float w = width_ * (1.30f + (i % 3) * 0.40f);
        float h = w / std::max(0.75f, pair.aspect);
        float y = (0.10f + i * 0.13f) * height_;
        bool isDark = (i % 2 == 0);
        float tr = (isDark ? 0.66f : 0.79f) * dm * twR;
        float tg = (isDark ? 0.56f : 0.70f) * dm * twG;
        float tb = (isDark ? 0.45f : 0.56f) * dm * twB;
        queueCloud(pair, p.xNorm * width_, y, w, h,
                   0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1, 0,
                   std::min(1.0f, tr), std::min(1.0f, tg), std::clamp(tb, 0.0f, 1.0f),
                   0.22f + (i % 3) * 0.06f, 1.05f, 0.0f, 0.0f, p.seed);
    }
}

void WeatherRenderer::buildDustGrains(float dt, bool paused, float nightFactor) {
    if (!texSnowBg_.valid()) return;
    float dm = lerpF(1.0f, 0.46f, nightFactor);
    for (size_t i = 0; i < dustMotes_.size(); ++i) {
        auto& m = dustMotes_[i];
        if (!paused) {
            m.x += m.speed * dt;
            if (m.x > 1.05f) {
                m.x = -0.05f;
                m.y = rand01();
            }
        }
        int cell = static_cast<int>(i % 8);
        int col = cell % 4;
        int row = cell / 4;
        float sz = width_ * m.size;
        queueSprite(texSnowBg_, m.x * width_, m.y * height_, sz * 1.4f, sz, 0.0f,
                    col * 0.25f, row * 0.5f, 0.25f, 0.5f,
                    0.87f * dm, 0.79f * dm, 0.66f * dm, m.alpha, false, true);
    }
}

void WeatherRenderer::buildHellClouds(float dt, bool paused) {
    if (!stratusBlanket_.empty()) {
        float hShd[3] = {0.22f, 0.02f, 0.01f};
        float hMid[3] = {0.58f, 0.12f, 0.02f};
        float hSun[3] = {0.96f, 0.48f, 0.08f};
        float hRim[3] = {1.00f, 0.82f, 0.28f};
        buildCloudBlanket(stratusBlanket_, 0.11f, 0.34f, 0.008f, 0.56f,
                          hShd, hMid, hSun, hRim, 0.12f, -0.92f, 0.32f, 0.0f);
    }
    const auto& list = !cumulusL_.empty() ? cumulusL_ : nimboL_;
    if (list.empty() || cloudParticles_.empty()) return;
    for (int i = 0; i < 6; ++i) {
        auto& p = cloudParticles_[(i * 3) % cloudParticles_.size()];
        if (!paused) {
            p.xNorm += p.speedNorm * 1.6f * dt;
            if (p.xNorm > 1.85f) p.xNorm = -0.85f;
        }
        const auto& pair = list[i % list.size()];
        float w = width_ * (0.84f + (i % 3) * 0.28f);
        float h = w / std::max(0.6f, pair.aspect);
        float y = (0.08f + (i % 3) * 0.14f) * height_;
        queueCloud(pair, p.xNorm * width_, y, w, h,
                   0.26f, 0.03f, 0.01f, 1.00f, 0.58f, 0.09f, 0.68f, 0.14f, 0.02f, 1.00f, 0.86f, 0.32f,
                   0.12f, -0.92f, 0.32f, 1.0f, 1.0f, 1.0f, 0.88f,
                   0.86f, 1.0f, 0.0f, p.seed, 1.0f, 0.0f, 0.0f, 0.50f, 0.78f, 0.50f);
    }
}

void WeatherRenderer::buildCorruptionClouds(float dt, bool paused) {
    const auto& list = !nimboL_.empty() ? nimboL_ : cumulusL_;
    if (list.empty() || cloudParticles_.empty()) return;
    for (int i = 0; i < 5; ++i) {
        auto& p = cloudParticles_[(i * 3 + 1) % cloudParticles_.size()];
        if (!paused) {
            p.xNorm += p.speedNorm * 1.2f * dt;
            if (p.xNorm > 1.85f) p.xNorm = -0.85f;
        }
        const auto& pair = list[i % list.size()];
        float w = width_ * (0.88f + (i % 2) * 0.36f);
        float h = w / std::max(0.6f, pair.aspect);
        float y = (0.08f + (i % 3) * 0.13f) * height_;
        queueCloud(pair, p.xNorm * width_, y, w, h,
                   0.10f, 0.03f, 0.19f, 0.76f, 0.40f, 1.00f, 0.35f, 0.12f, 0.56f, 0.90f, 0.66f, 1.00f,
                   -0.35f, 0.68f, 0.45f, 1.0f, 1.0f, 1.0f, 0.80f,
                   1.04f, 1.0f, 0.0f, p.seed, 1.0f, 0.0f, 0.0f, 0.30f, 0.15f, 0.35f);
    }
}

void WeatherRenderer::buildAuroraClouds(float dt, bool paused) {
    const auto& list = !cirrusL_.empty() ? cirrusL_ : altoL_;
    if (list.empty() || cloudParticles_.empty()) return;
    for (int i = 0; i < 4; ++i) {
        auto& p = cloudParticles_[(i * 4 + 2) % cloudParticles_.size()];
        if (!paused) {
            p.xNorm += p.speedNorm * 0.55f * dt;
            if (p.xNorm > 1.85f) p.xNorm = -0.85f;
        }
        const auto& pair = list[i % list.size()];
        float w = width_ * (0.90f + (i % 2) * 0.32f);
        float h = w / std::max(0.65f, pair.aspect);
        float y = (0.14f + (i % 3) * 0.17f) * height_;
        queueCloud(pair, p.xNorm * width_, y, w, h,
                   0.04f, 0.11f, 0.18f, 0.24f, 0.94f, 0.78f, 0.09f, 0.32f, 0.42f, 0.38f, 1.00f, 0.86f,
                   0.05f, 0.82f, 0.40f, 1.0f, 1.0f, 1.0f, 0.42f,
                   0.92f, 1.0f, 0.0f, p.seed, 1.0f, 0.0f, 0.78f, 0.50f, 0.36f, 0.34f);
    }
}

void WeatherRenderer::buildLostForestMist(float dt, bool paused) {
    if (!wispy_.empty() && !cloudParticles_.empty()) {
        for (int i = 0; i < 5; ++i) {
            auto& p = cloudParticles_[(i * 2) % cloudParticles_.size()];
            if (!paused) {
                p.xNorm += (0.012f + (i % 2) * 0.006f) * dt;
                if (p.xNorm > 1.85f) p.xNorm = -0.85f;
            }
            const auto& pair = wispy_[i % wispy_.size()];
            float w = width_ * (1.18f + (i % 2) * 0.34f);
            float h = w / std::max(0.7f, pair.aspect);
            float y = (0.20f + i * 0.16f) * height_;
            queueCloud(pair, p.xNorm * width_, y, w, h,
                       0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1, 0,
                       0.32f, 0.78f, 0.56f, 0.18f + (i % 2) * 0.06f, 1.0f, 0.0f, 0.0f, p.seed);
        }
    }
}

void WeatherRenderer::buildDreamspaceClouds(float dt, bool paused) {
    // Volumetric clouds inspired by Corruption, re-paletted to dreamy pastel pink -> pearl white
    const auto& list = !nimboL_.empty() ? nimboL_ : cumulusL_;
    if (list.empty() || cloudParticles_.empty()) return;
    for (int i = 0; i < 5; ++i) {
        auto& p = cloudParticles_[(i * 3 + 1) % cloudParticles_.size()];
        if (!paused) {
            p.xNorm += p.speedNorm * 1.05f * dt;
            if (p.xNorm > 1.85f) p.xNorm = -0.85f;
        }
        const auto& pair = list[i % list.size()];
        float w = width_ * (0.90f + (i % 2) * 0.34f);
        float h = w / std::max(0.6f, pair.aspect);
        float y = (0.09f + (i % 3) * 0.14f) * height_;
        queueCloud(pair, p.xNorm * width_, y, w, h,
                   0.86f, 0.42f, 0.68f, 1.00f, 0.96f, 0.99f, 0.96f, 0.72f, 0.88f, 1.00f, 0.99f, 1.00f,
                   -0.30f, 0.72f, 0.45f, 1.0f, 1.0f, 1.0f, 0.76f,
                   1.04f, 1.0f, 0.0f, p.seed, 1.0f, 0.0f, 0.0f, 0.34f, 0.16f, 0.36f);
    }
}

void WeatherRenderer::buildRadiantForestClouds(float dt, bool paused) {
    const auto& list = !cumulusL_.empty() ? cumulusL_ : altoL_;
    if (list.empty() || cloudParticles_.empty()) return;
    for (int i = 0; i < 5; ++i) {
        auto& p = cloudParticles_[(i * 3) % cloudParticles_.size()];
        if (!paused) {
            p.xNorm += p.speedNorm * 0.60f * dt;
            if (p.xNorm > 1.85f) p.xNorm = -0.85f;
        }
        const auto& pair = list[i % list.size()];
        float w = width_ * (0.82f + (i % 3) * 0.26f);
        float h = w / std::max(0.6f, pair.aspect);
        float y = (0.14f + (i % 3) * 0.17f) * height_;
        queueCloud(pair, p.xNorm * width_, y, w, h,
                   0.52f, 0.60f, 0.24f, 1.00f, 0.98f, 0.82f, 0.84f, 0.84f, 0.48f, 1.00f, 1.00f, 0.90f,
                   0.0f, 0.84f, 0.42f, 1.0f, 1.0f, 1.0f, 0.72f,
                   1.05f, 1.0f, 0.0f, p.seed, 1.0f, 0.0f, 0.18f, 0.50f, 0.06f, 0.38f);
    }
}

void WeatherRenderer::buildHeavenClouds(float dt, bool paused) {
    const auto& list = !cumulusL_.empty() ? cumulusL_ : altoL_;
    if (list.empty() || cloudParticles_.empty()) return;
    for (int i = 0; i < 6; ++i) {
        auto& p = cloudParticles_[(i * 3) % cloudParticles_.size()];
        if (!paused) {
            p.xNorm += p.speedNorm * 0.65f * dt;
            if (p.xNorm > 1.85f) p.xNorm = -0.85f;
        }
        const auto& pair = list[i % list.size()];
        float w = width_ * (0.80f + (i % 3) * 0.28f);
        float h = w / std::max(0.6f, pair.aspect);
        float y = (0.14f + (i % 3) * 0.18f) * height_;
        queueCloud(pair, p.xNorm * width_, y, w, h,
                   0.76f, 0.65f, 0.44f, 1.00f, 0.99f, 0.94f, 0.93f, 0.88f, 0.76f, 1.00f, 1.00f, 0.98f,
                   -0.45f, 0.78f, 0.42f, 1.0f, 1.0f, 1.0f, 0.86f,
                   1.06f, 1.0f, 0.0f, p.seed, 1.0f, 0.0f, 0.0f, 0.28f, 0.055f, 0.42f);
    }
}

void WeatherRenderer::buildNullMist(float dt, bool paused) {
    if (wispy_.empty() || cloudParticles_.empty()) return;
    for (int i = 0; i < 3; ++i) {
        auto& p = cloudParticles_[i % cloudParticles_.size()];
        if (!paused) {
            p.xNorm += 0.005f * dt;
            if (p.xNorm > 1.85f) p.xNorm = -0.85f;
        }
        const auto& pair = wispy_[i % wispy_.size()];
        float w = width_ * 1.15f;
        float h = w / std::max(0.7f, pair.aspect);
        queueCloud(pair, p.xNorm * width_, (0.28f + i * 0.22f) * height_, w, h,
                   0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1, 0,
                   0.92f, 0.93f, 0.95f, 0.14f, 1.0f, 0.0f, 0.0f, p.seed);
    }
}

void WeatherRenderer::buildGlitchClouds(float dt, bool paused) {
    const auto& list = !cumulusL_.empty() ? cumulusL_ : wispy_;
    if (list.empty() || cloudParticles_.empty()) return;
    const float palette[4][3] = {
        {0.23f, 0.89f, 0.48f},
        {0.05f, 0.85f, 1.00f},
        {1.00f, 0.14f, 0.56f},
        {0.95f, 0.92f, 0.18f},
    };
    for (int i = 0; i < 6; ++i) {
        auto& p = cloudParticles_[(i * 3) % cloudParticles_.size()];
        if (!paused) {
            p.xNorm += p.speedNorm * (1.8f + (i % 3) * 0.9f) * dt;
            if (p.xNorm > 1.85f) p.xNorm = -0.85f;
        }
        float step = std::floor(timeSec_ * (5.0f + (i % 3) * 2.0f) + i * 1.7f);
        float jitterX = (std::sin(step * 12.9898f) > 0.78f) ? (std::cos(step * 78.233f) * 0.12f) : 0.0f;
        float jitterY = (std::sin(step * 4.123f) > 0.84f) ? (std::sin(step * 23.17f) * 0.04f) : 0.0f;
        float scaleJitter = 0.75f + 0.65f * std::fabs(std::sin(step * 2.13f + i));
        const auto& pair = list[i % list.size()];
        float w = width_ * (0.42f + (i % 3) * 0.24f) * scaleJitter;
        float h = (w / std::max(0.6f, pair.aspect)) * (0.55f + (i % 2) * 0.55f);
        int palIdx = std::abs(i + static_cast<int>(step)) % 4;
        queueCloud(pair, (p.xNorm + jitterX) * width_, (0.10f + (i % 4) * 0.18f + jitterY) * height_, w, h,
                   0.35f, 0.35f, 0.35f, 0.9f, 0.9f, 0.9f, 0.6f, 0.6f, 0.6f, 0.8f, 0.8f, 0.8f,
                   0.5f, 0.5f, 0.7f, palette[palIdx][0], palette[palIdx][1], palette[palIdx][2], 0.72f,
                   1.25f, 1.0f, 1.0f, p.seed);
    }
}

void WeatherRenderer::buildNebula(float r, float g, float b, float a) {
    queueSprite(texNebula_, width_ * 0.5f, height_ * 0.30f, width_ * 1.45f, height_ * 0.60f, 0.0f,
                0, 0, 1, 1, r, g, b, a, true, true);
}

void WeatherRenderer::buildStars(float intensity, float glowBoost, float twilightMask) {
    if (!texSpark_.valid()) return;
    for (const auto& s : stars_) {
        float twinkle = 0.55f + 0.45f * std::sin(timeSec_ * s.freq + s.phase);
        float horizonFade = (twilightMask > 0.01f)
            ? (1.0f - std::clamp(s.y * 1.15f, 0.0f, 1.0f) * twilightMask)
            : 1.0f;
        float a = std::clamp(s.baseAlpha * twinkle * intensity * horizonFade, 0.0f, 1.0f);
        if (a <= 0.005f) continue;
        float sz = width_ * s.size * (0.9f + 0.25f * twinkle);
        queueSprite(texSpark_, s.x * width_, s.y * height_, sz, sz, 0.0f,
                    0, 0, 1, 1, 0.88f + s.warm * 0.12f, 0.92f + s.warm * 0.05f, 1.0f - s.warm * 0.14f,
                    a * glowBoost, true, true);
    }
}

void WeatherRenderer::buildShootingStars(float dt, bool paused, float spawnChancePerSec) {
    if (!texShootingStar_.valid()) return;
    if (!paused && timeSec_ >= nextMeteorTime_) {
        for (auto& m : meteors_) {
            if (!m.active) {
                m.active = true;
                m.x = 0.05f + rand01() * 0.55f;
                m.y = 0.04f + rand01() * 0.35f;
                m.vx = 0.65f + rand01() * 0.35f;
                m.vy = 0.28f + rand01() * 0.20f;
                m.life = 0.0f;
                m.maxLife = 0.75f + rand01() * 0.45f;
                m.len = 0.26f + rand01() * 0.18f;
                break;
            }
        }
        nextMeteorTime_ = timeSec_ + (1.0f / std::max(0.05f, spawnChancePerSec)) * (0.5f + rand01());
    }
    for (auto& m : meteors_) {
        if (!m.active) continue;
        if (!paused) {
            m.life += dt;
            m.x += m.vx * dt;
            m.y += m.vy * dt;
            if (m.life >= m.maxLife) {
                m.active = false;
                continue;
            }
        }
        float u = m.life / m.maxLife;
        float alpha = std::clamp(std::sin(u * PI_F), 0.0f, 1.0f);
        float ang = std::atan2(-m.vy * height_, -m.vx * width_);
        queueSprite(texShootingStar_, m.x * width_, m.y * height_,
                    width_ * m.len, width_ * 0.014f, ang,
                    0, 0, 1, 1, 0.90f, 0.96f, 1.0f, alpha * 0.95f, true, true);
    }
}

void WeatherRenderer::buildRisingMotes(float dt, bool paused, float r, float g, float b, float aMul) {
    if (!texSpark_.valid()) return;
    for (auto& m : embers_) {
        if (!paused) {
            m.y -= m.speed * dt;
            if (m.y < -0.05f) {
                m.y = 1.05f;
                m.x = rand01();
            }
        }
        float sway = std::sin(timeSec_ * 1.4f + m.phase) * 0.015f;
        float sz = width_ * m.size;
        queueSprite(texSpark_, (m.x + sway) * width_, m.y * height_, sz, sz, 0.0f,
                    0, 0, 1, 1, r, g, b, m.alpha * aMul, true, true);
    }
}

bool WeatherRenderer::renderFrame(float dtRaw, SharedEngineState& shared) {
    if (!initialized_ || ctx_.swapchain == VK_NULL_HANDLE || swapchainFbs_.empty()) return false;

    const auto frameStart = std::chrono::steady_clock::now();
    float dt = std::clamp(dtRaw, 0.001f, 0.05f);

    FrameSync& frame = frames_[currentFrame_];
    vkWaitForFences(ctx_.device, 1, &frame.inFlight, VK_TRUE, UINT64_MAX);

    // Read completed async GPU luminance from previous use of this frame slot (zero stall!)
    if (frame.lumBuf.mapped) {
        Vec4 lum = *static_cast<const Vec4*>(frame.lumBuf.mapped);
        if (std::isfinite(lum.x) && std::isfinite(lum.y)) {
            lastAvgLum_ = std::clamp(lum.x, 0.0f, 1.0f);
            lastClockLum_ = std::clamp(lum.y, 0.0f, 1.0f);
        }
    }

    uint32_t imageIndex = 0;
    VkResult acqRes = vkAcquireNextImageKHR(ctx_.device, ctx_.swapchain, UINT64_MAX,
                                            frame.imageAvail, VK_NULL_HANDLE, &imageIndex);
    if (acqRes == VK_ERROR_OUT_OF_DATE_KHR) {
        return false; // Caller recreates swapchain
    } else if (acqRes != VK_SUCCESS && acqRes != VK_SUBOPTIMAL_KHR) {
        LOGE("vkAcquireNextImageKHR failed: %d", acqRes);
        return false;
    }

    vkResetFences(ctx_.device, 1, &frame.inFlight);

    // Process any pending cached-glyph text mask uploads (1x/sec or on layout/text change only!)
    for (uint32_t slot = 0; slot < MAX_TEXT_LAYERS; ++slot) {
        PendingMaskUpload pending;
        if (shared.takePendingMask(slot, pending)) {
            vkDeviceWaitIdle(ctx_.device);
            ctx_.destroyImage(textMaskImg_[slot]);
            if (ctx_.uploadTextureRgba(pending.rgba.data(), pending.width, pending.height, false, textMaskImg_[slot])) {
                writeTex3Set(textMaskSet_[slot], sceneImg_.view, ctx_.linearClamp,
                             blurImgB_.view, ctx_.linearClamp, textMaskImg_[slot].view, ctx_.linearClamp);
            }
        }
    }

    // Snapshot shared UI state once per frame
    shared.snapshot(snapWeather_, snapGlass_, snapText_);

    // Extract live rain splash colliders from active Liquid Glass cards
    activeColliders_.clear();
    const float invW = 1.0f / std::max(1.0f, static_cast<float>(width_));
    const float invH = 1.0f / std::max(1.0f, static_cast<float>(height_));
    for (const auto& gs : snapGlass_) {
        uint32_t flags = static_cast<uint32_t>(gs.extra.z + 0.5f);
        if ((flags & GLASS_FLAG_COLLIDES_RAIN) && gs.morphParams.z > 0.2f && gs.rect.z > 40.0f) {
            float nl = gs.rect.x * invW;
            float nt = gs.rect.y * invH;
            float nr = (gs.rect.x + gs.rect.z) * invW;
            float nb = (gs.rect.y + gs.rect.w) * invH;
            if (nt >= 0.03f && nt <= 0.90f && (nr - nl) >= 0.20f) {
                activeColliders_.push_back({nl, nt, nr, nb});
                if (activeColliders_.size() >= MAX_COLLIDERS) break;
            }
        }
    }

    if (!snapWeather_.paused) timeSec_ += dt;

    std::string biome = SkyPaletteEngine::normalizeKey(snapWeather_.biome);
    if (biome.empty()) biome = "NORMAL";
    std::string regime = SkyPaletteEngine::normalizeKey(snapWeather_.cloudRegime);

    float targetDeg = resolveTargetSolarDeg(snapWeather_);
    if (!solarInit_) {
        curSolarDeg_ = targetDeg;
        solarInit_ = true;
    } else if (!snapWeather_.paused) {
        float delta = targetDeg - curSolarDeg_;
        while (delta > 215.0f) delta -= 360.0f;
        while (delta <= -145.0f) delta += 360.0f;
        float step;
        if (std::fabs(delta) <= 20.0f) {
            step = delta * std::clamp(dt * 3.0f, 0.0f, 1.0f);
        } else {
            float vel = std::clamp(delta * 2.2f, -115.0f, 115.0f);
            step = vel * dt;
            if (std::fabs(step) > std::fabs(delta)) step = delta;
        }
        curSolarDeg_ += step;
        while (curSolarDeg_ >= 270.0f) curSolarDeg_ -= 360.0f;
        while (curSolarDeg_ < -90.0f) curSolarDeg_ += 360.0f;
    }

    bool isPM = (curSolarDeg_ >= 90.0f);
    float elev = isPM ? (180.0f - curSolarDeg_) : curSolarDeg_;

    float sunAlpha = smoothstepF(-4.0f, 10.0f, elev);
    float celestialFade = std::clamp((10.0f - elev) / 18.0f, 0.0f, 1.0f);
    float starFade = std::pow(celestialFade, 1.35f);
    float moonFade = std::pow(celestialFade, 1.25f);
    float twilightFactor = smoothstepF(14.0f, 3.0f, elev) * smoothstepF(-10.0f, -1.0f, elev);
    float nightFactor = smoothstepF(2.0f, -10.0f, elev);

    // Sequenced 4-stage weather transition state machine:
    //   IDLE -> FADE_OUT (previous elements fade out) -> GRADIENT_LERP (sky morph in L*a*b*)
    //        -> FADE_IN (next elements fade in) -> IDLE
    constexpr float kFadeOutDur = 0.45f;
    constexpr float kGradientDur = 0.65f;
    constexpr float kFadeInDur = 0.55f;
    auto isEmptyBiome = [](const std::string& b) {
        return b == "LOADING" || b == "TERMINATED";
    };

    const bool fxOn = snapWeather_.effectsEnabled;
    if (!paletteInit_) {
        displayBiome_ = biome;
        targetBiome_ = biome;
        transPhase_ = WeatherTransPhase::IDLE;
        transT_ = 0.0f;
        elementAlpha_ = 1.0f;
        palette_.evaluate(displayBiome_, elev, isPM, tgtPalette_);
        curPalette_.copyFrom(tgtPalette_);
        paletteInit_ = true;
    } else {
        if (biome != targetBiome_) {
            if (transPhase_ == WeatherTransPhase::IDLE) {
                targetBiome_ = biome;
                if (!fxOn || isEmptyBiome(displayBiome_)) {
                    transStartPalette_.copyFrom(curPalette_);
                    transPhase_ = WeatherTransPhase::GRADIENT_LERP;
                    transT_ = 0.0f;
                    elementAlpha_ = 0.0f;
                } else {
                    transPhase_ = WeatherTransPhase::FADE_OUT;
                    transT_ = 0.0f;
                }
            } else if (transPhase_ == WeatherTransPhase::FADE_OUT) {
                targetBiome_ = biome;
            } else if (transPhase_ == WeatherTransPhase::GRADIENT_LERP) {
                transStartPalette_.copyFrom(curPalette_);
                targetBiome_ = biome;
                transT_ = 0.0f;
            } else { // FADE_IN
                targetBiome_ = biome;
                transPhase_ = WeatherTransPhase::FADE_OUT;
                transT_ = std::clamp(1.0f - elementAlpha_, 0.0f, 1.0f);
            }
        }

        switch (transPhase_) {
            case WeatherTransPhase::IDLE:
                elementAlpha_ = fxOn ? 1.0f : 0.0f;
                palette_.evaluate(displayBiome_, elev, isPM, tgtPalette_);
                curPalette_.lerpToward(tgtPalette_, std::clamp(dt * 10.0f, 0.0f, 1.0f));
                break;
            case WeatherTransPhase::FADE_OUT:
                transT_ = std::min(1.0f, transT_ + dt / kFadeOutDur);
                elementAlpha_ = 1.0f - smoothstepF(0.0f, 1.0f, transT_);
                palette_.evaluate(displayBiome_, elev, isPM, tgtPalette_);
                curPalette_.lerpToward(tgtPalette_, std::clamp(dt * 10.0f, 0.0f, 1.0f));
                if (!fxOn || transT_ >= 1.0f) {
                    elementAlpha_ = 0.0f;
                    transStartPalette_.copyFrom(curPalette_);
                    transPhase_ = WeatherTransPhase::GRADIENT_LERP;
                    transT_ = 0.0f;
                }
                break;
            case WeatherTransPhase::GRADIENT_LERP:
                elementAlpha_ = 0.0f;
                transT_ = std::min(1.0f, transT_ + dt / kGradientDur);
                palette_.evaluate(targetBiome_, elev, isPM, tgtPalette_);
                SkyPaletteEngine::lerpPaletteLab(transStartPalette_, tgtPalette_,
                                                 smoothstepF(0.0f, 1.0f, transT_), curPalette_);
                if (!fxOn || transT_ >= 1.0f) {
                    curPalette_.copyFrom(tgtPalette_);
                    displayBiome_ = targetBiome_;
                    if (!fxOn || isEmptyBiome(displayBiome_)) {
                        transPhase_ = WeatherTransPhase::IDLE;
                        elementAlpha_ = fxOn ? 1.0f : 0.0f;
                        transT_ = 0.0f;
                    } else {
                        transPhase_ = WeatherTransPhase::FADE_IN;
                        transT_ = 0.0f;
                        elementAlpha_ = 0.0f;
                    }
                }
                break;
            case WeatherTransPhase::FADE_IN:
                transT_ = std::min(1.0f, transT_ + dt / kFadeInDur);
                elementAlpha_ = smoothstepF(0.0f, 1.0f, transT_);
                palette_.evaluate(displayBiome_, elev, isPM, tgtPalette_);
                curPalette_.lerpToward(tgtPalette_, std::clamp(dt * 10.0f, 0.0f, 1.0f));
                if (!fxOn || transT_ >= 1.0f) {
                    transPhase_ = WeatherTransPhase::IDLE;
                    elementAlpha_ = fxOn ? 1.0f : 0.0f;
                    transT_ = 0.0f;
                }
                break;
        }
    }

    int targetIdx = (regime == "ALTOSTRATUS") ? 1
                  : (regime == "CUMULUS") ? 2
                  : (regime == "CLEAR") ? 3 : 0;
    float blendRate = std::clamp(dt * 0.6f, 0.0f, 1.0f);
    for (int ri = 0; ri < 4; ++ri) {
        float tgt = (ri == targetIdx) ? 1.0f : 0.0f;
        regimeWeights_[ri] += (tgt - regimeWeights_[ri]) * blendRate;
    }

    // Build weather command lists
    cloudDataList_.clear();
    cloudCmdList_.clear();
    moonCmdList_.clear();
    spriteDataList_.clear();
    spriteBatches_.clear();

    float nightU = (curSolarDeg_ >= 180.0f) ? (curSolarDeg_ - 180.0f) : (curSolarDeg_ + 180.0f);
    float nightT = std::clamp(nightU / 180.0f, 0.0f, 1.0f);
    float moonX = lerpF(-0.14f, 1.14f, nightT);
    float moonY = 0.31f - 0.235f * std::sin(nightT * PI_F);

    bool paused = snapWeather_.paused;
    if (fxOn && elementAlpha_ > 0.004f) {
        const std::string& activeBiome = displayBiome_;
        if (activeBiome == "LOADING" || activeBiome == "TERMINATED") {
            // Calm stock blue gradient only
        } else if (activeBiome == "NORMAL") {
            if (starFade > 0.02f) buildStars(starFade, 0.92f, twilightFactor);
            if (elev <= -6.0f) buildShootingStars(dt, paused, 0.18f);
            if (moonFade > 0.02f) {
                const auto& mTex = texMoonCrescent_.valid() ? texMoonCrescent_ : texMoonFull_;
                queueMoon(moonX, moonY, 0.30f, 0.04f + 0.10f * nightFactor,
                          1.0f, 0.98f, 0.94f, mTex, std::clamp(moonFade * 0.96f, 0.0f, 0.96f));
            }
            if (sunAlpha > 0.01f) buildSunRig(false, isPM, elev, sunAlpha, curSolarDeg_, false);
            buildSkyCloudRegime(dt, paused, lerpF(0.92f, 0.48f, nightFactor),
                                nightFactor, twilightFactor, isPM, lerpF(1.0f, 0.72f, nightFactor), curSolarDeg_);
        } else if (activeBiome == "WINDY") {
            if (starFade > 0.02f) buildStars(starFade * 0.95f, 0.88f, twilightFactor);
            if (moonFade > 0.02f) {
                const auto& mTex = texMoonCrescent_.valid() ? texMoonCrescent_ : texMoonFull_;
                queueMoon(moonX, moonY, 0.30f, 0.04f + 0.10f * nightFactor,
                          0.95f, 0.96f, 1.0f, mTex, std::clamp(moonFade * 0.96f, 0.0f, 0.96f));
            }
            if (sunAlpha > 0.01f) buildSunRig(false, isPM, elev, sunAlpha * 0.96f, curSolarDeg_, false);
            buildSkyCloudRegime(dt, paused, lerpF(0.94f, 0.64f, nightFactor),
                                nightFactor, twilightFactor, isPM, 2.6f, curSolarDeg_);
            buildWindRibbons(dt, paused, lerpF(1.0f, 0.88f, nightFactor),
                             lerpF(1.0f, 0.93f, nightFactor), 1.0f, lerpF(1.0f, 0.85f, nightFactor));
        } else if (activeBiome == "RAINY") {
            float nm = lerpF(1.0f, 0.36f, nightFactor);
            float rShd[3] = {0.24f * nm, 0.29f * nm, 0.37f * nm};
            float rMid[3] = {0.45f * nm, 0.50f * nm, 0.59f * nm};
            float rSun[3] = {std::min(1.0f, 0.78f * nm + 0.10f * twilightFactor), 0.82f * nm, 0.89f * nm};
            float rRim[3] = {std::min(1.0f, 0.86f * nm + 0.12f * twilightFactor), 0.90f * nm, 0.95f * nm};
            if (!cumulonimbusS_.empty()) {
                buildCloudBlanket(cumulonimbusS_, 0.16f, 0.46f, 0.010f, 0.84f, rShd, rMid, rSun, rRim, -0.15f, 0.88f, 0.32f, 0.0f);
            }
            buildCloudBlanket(stratusBlanket_, 0.13f, 0.36f, 0.014f, 0.72f, rShd, rMid, rSun, rRim, -0.15f, 0.88f, 0.32f, 0.0f);
            buildStormClouds(dt, paused, nimboL_, cumulusM_, rShd, rMid, rSun, rRim, -0.15f, 0.88f, 0.32f, 0.0f, 0.82f);
            buildRainMistShafts(lerpF(0.18f, 0.07f, nightFactor));
            buildRain(dt, paused);
        } else if (activeBiome == "SNOWY") {
            float nm = lerpF(1.0f, 0.36f, nightFactor);
            float sShd[3] = {0.44f * nm, 0.54f * nm, 0.68f * nm};
            float sMid[3] = {0.64f * nm, 0.73f * nm, 0.84f * nm};
            float sSun[3] = {0.90f * nm, 0.94f * nm, 0.98f * nm};
            float sRim[3] = {
                std::min(1.0f, 0.95f * nm + 0.05f * twilightFactor),
                0.97f * nm,
                std::clamp(1.00f * nm - 0.06f * twilightFactor, 0.0f, 1.0f),
            };
            buildCloudBlanket(altoBlanket_, 0.19f, 0.44f, 0.008f, 0.80f, sShd, sMid, sSun, sRim, -0.10f, 0.86f, 0.35f, 0.45f);
            buildStormClouds(dt, paused, altoL_, nimboL_, sShd, sMid, sSun, sRim, -0.10f, 0.86f, 0.35f, 0.30f, 0.76f);
            buildSnow(dt, paused);
        } else if (activeBiome == "SAND STORM" || activeBiome == "SANDSTORM") {
            buildSandstormSheets(dt, paused, nightFactor, twilightFactor);
            buildDustGrains(dt, paused, nightFactor);
        } else if (activeBiome == "HELL") {
            buildHellClouds(dt, paused);
            buildRisingMotes(dt, paused, 1.0f, 0.82f, 0.22f, 1.0f);
        } else if (activeBiome == "STARFALL") {
            buildNebula(0.18f, 0.40f, 1.0f, 0.28f);
            buildStars(1.4f, 1.0f);
            buildShootingStars(dt, paused, 0.65f);
            queueMoon(0.76f, 0.16f, 0.40f, 0.16f, 0.88f, 0.94f, 1.0f, texMoonFull_);
        } else if (activeBiome == "CORRUPTION") {
            buildCorruptionClouds(dt, paused);
            buildWindRibbons(dt, paused, 0.82f, 0.54f, 1.0f, 1.10f);
            buildRisingMotes(dt, paused, 0.80f, 0.42f, 1.0f, 0.70f);
        } else if (activeBiome == "NULL") {
            buildNullMist(dt, paused);
        } else if (activeBiome == "HEAVEN") {
            buildSunRig(true, false, 28.0f, 1.0f, 56.0f, true);
            buildHeavenClouds(dt, paused);
            buildRisingMotes(dt, paused, 1.0f, 0.95f, 0.72f, 0.85f);
        } else if (activeBiome == "GLITCHED") {
            buildGlitchClouds(dt, paused);
        } else if (activeBiome == "AURORA") {
            buildNebula(0.06f, 0.45f, 0.48f, 0.16f);
            buildStars(1.25f, 1.0f);
            buildShootingStars(dt, paused, 0.24f);
            buildAuroraClouds(dt, paused);
        } else if (activeBiome == "LOST FOREST") {
            buildLostForestMist(dt, paused);
            buildRisingMotes(dt, paused, 0.74f, 1.00f, 0.42f, 0.88f);
        } else if (activeBiome == "DREAMSPACE") {
            buildDreamspaceClouds(dt, paused);
            buildWindRibbons(dt, paused, 1.00f, 0.80f, 0.94f, 1.05f);
            buildRisingMotes(dt, paused, 1.00f, 0.88f, 0.97f, 0.82f);
        } else if (activeBiome == "CYBERSPACE") {
            buildNebula(0.06f, 0.36f, 0.95f, 0.14f);
            buildRisingMotes(dt, paused, 0.35f, 0.88f, 1.00f, 0.42f);
        } else if (activeBiome == "THE RADIANT FOREST") {
            buildSunRig(true, false, 34.0f, 0.72f, 56.0f, true);
            buildRadiantForestClouds(dt, paused);
            buildRisingMotes(dt, paused, 1.00f, 0.96f, 0.56f, 0.90f);
        } else if (activeBiome == "SINGULARITY") {
            buildStars(0.85f, 0.82f);
            buildRisingMotes(dt, paused, 1.00f, 0.58f, 0.16f, 0.58f);
        } else {
            buildRisingMotes(dt, paused, 1.0f, 1.0f, 1.0f, 0.22f);
        }
    }

    // Upload per-frame SSBOs directly to persistently mapped memory
    if (!cloudDataList_.empty()) {
        std::memcpy(frame.cloudBuf.mapped, cloudDataList_.data(), cloudDataList_.size() * sizeof(CloudDrawData));
    }
    if (!spriteDataList_.empty()) {
        std::memcpy(frame.spriteBuf.mapped, spriteDataList_.data(), spriteDataList_.size() * sizeof(SpriteInstance));
    }
    // Partition frosted glass surfaces into 3 layers:
    //   0 = scrollable content (under edge blur gradient)
    //   1 = chrome (navbar, FABs, compact PC pill — crisp above edge blur gradient)
    //   2 = modals & lifted drag (crisp above full-screen depth_scrim)
    glassLayer0_.clear();
    glassLayer1_.clear();
    glassLayer2_.clear();
    for (const auto& gs : snapGlass_) {
        if (glassLayer0_.size() + glassLayer1_.size() + glassLayer2_.size() >= MAX_GLASS_SURFACES) break;
        if (gs.extra.w >= 1.5f) {
            glassLayer2_.push_back(gs);
        } else if (gs.extra.w >= 0.5f) {
            glassLayer1_.push_back(gs);
        } else {
            glassLayer0_.push_back(gs);
        }
    }
    const uint32_t layer0Count = static_cast<uint32_t>(glassLayer0_.size());
    const uint32_t layer1Count = static_cast<uint32_t>(glassLayer1_.size());
    const uint32_t layer2Count = static_cast<uint32_t>(glassLayer2_.size());
    auto* gPtr = static_cast<GlassSurface*>(frame.glassBuf.mapped);
    if (layer0Count > 0) std::memcpy(gPtr, glassLayer0_.data(), layer0Count * sizeof(GlassSurface));
    if (layer1Count > 0) std::memcpy(gPtr + layer0Count, glassLayer1_.data(), layer1Count * sizeof(GlassSurface));
    if (layer2Count > 0) std::memcpy(gPtr + layer0Count + layer1Count, glassLayer2_.data(), layer2Count * sizeof(GlassSurface));

    // Record command buffer
    VkCommandBuffer cmd = frame.cmdBuf;
    vkResetCommandBuffer(cmd, 0);
    VkCommandBufferBeginInfo bi{};
    bi.sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO;
    bi.flags = VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT;
    vkBeginCommandBuffer(cmd, &bi);

    uint32_t drawCalls = 0;

    // ---------------------------------------------------------
    // PASS 1: Weather Scene (full resolution -> sceneImg_)
    // ---------------------------------------------------------
    {
        VkRenderPassBeginInfo rpbi{};
        rpbi.sType = VK_STRUCTURE_TYPE_RENDER_PASS_BEGIN_INFO;
        rpbi.renderPass = sceneRenderPass_;
        rpbi.framebuffer = sceneFb_;
        rpbi.renderArea = {{0, 0}, {width_, height_}};
        vkCmdBeginRenderPass(cmd, &rpbi, VK_SUBPASS_CONTENTS_INLINE);

        VkViewport vp{0.0f, 0.0f, static_cast<float>(width_), static_cast<float>(height_), 0.0f, 1.0f};
        VkRect2D sc{{0, 0}, {width_, height_}};
        vkCmdSetViewport(cmd, 0, 1, &vp);
        vkCmdSetScissor(cmd, 0, 1, &sc);

        // Sky fullscreen triangle
        float skyFxMode = 0.0f;
        if (displayBiome_ == "GLITCHED") skyFxMode = 1.0f;
        else if (displayBiome_ == "AURORA") skyFxMode = 2.0f;
        else if (displayBiome_ == "CYBERSPACE") skyFxMode = 3.0f;
        else if (displayBiome_ == "SINGULARITY") skyFxMode = 4.0f;
        else if (displayBiome_ == "LOST FOREST") skyFxMode = 5.0f;
        else if (displayBiome_ == "THE RADIANT FOREST") skyFxMode = 6.0f;
        else if (displayBiome_ == "DREAMSPACE") skyFxMode = 7.0f;
        float skyFxInt = (fxOn && skyFxMode > 0.5f) ? elementAlpha_ : 0.0f;
        float skyAspect = static_cast<float>(width_) / std::max(1.0f, static_cast<float>(height_));

        SkyPushConstants skyPc{};
        skyPc.topColor_midStop = {curPalette_.top[0], curPalette_.top[1], curPalette_.top[2], curPalette_.midStop};
        skyPc.midColor_time = {curPalette_.mid[0], curPalette_.mid[1], curPalette_.mid[2], timeSec_};
        skyPc.botColor_glitch = {curPalette_.bot[0], curPalette_.bot[1], curPalette_.bot[2], skyFxInt};
        skyPc.fxParams = {skyFxMode, skyAspect, 0.0f, 0.0f};
        vkCmdBindPipeline(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, skyPipe_);
        vkCmdPushConstants(cmd, skyLayout_, VK_SHADER_STAGE_FRAGMENT_BIT, 0, sizeof(skyPc), &skyPc);
        vkCmdDraw(cmd, 3, 1, 0, 0);
        drawCalls++;

        // Stars / Nebula (back sprites queued before clouds — actually note we draw moon & clouds in layered order)
        // Draw queued additive sky sprites (stars, nebula, shooting stars) BEFORE moon/clouds for proper depth!
        auto drawSpritesFiltered = [&](bool onlyAdditive) {
            if (spriteBatches_.empty()) return;
            vkCmdBindDescriptorSets(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, spriteLayout_, 1, 1, &frame.spriteSsboSet, 0, nullptr);
            SpritePushConstants spc{static_cast<float>(width_), static_cast<float>(height_), 0, 0};
            for (const auto& b : spriteBatches_) {
                if (b.additive != onlyAdditive) continue;
                vkCmdBindPipeline(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, b.additive ? spriteAddPipe_ : spriteAlphaPipe_);
                vkCmdBindDescriptorSets(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, spriteLayout_, 0, 1, &b.texSet, 0, nullptr);
                spc.baseInstance = b.start;
                vkCmdPushConstants(cmd, spriteLayout_, VK_SHADER_STAGE_VERTEX_BIT, 0, sizeof(spc), &spc);
                vkCmdDraw(cmd, 4, b.count, 0, 0);
                drawCalls++;
            }
        };

        // 1. Additive sprites (stars, nebula, meteors, embers)
        drawSpritesFiltered(true);

        // 2. Moon(s)
        if (!moonCmdList_.empty()) {
            vkCmdBindPipeline(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, moonPipe_);
            for (const auto& m : moonCmdList_) {
                vkCmdBindDescriptorSets(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, moonLayout_, 0, 1, &m.texSet, 0, nullptr);
                vkCmdPushConstants(cmd, moonLayout_, VK_SHADER_STAGE_VERTEX_BIT | VK_SHADER_STAGE_FRAGMENT_BIT,
                                   0, sizeof(MoonPushConstants), &m.pc);
                vkCmdDraw(cmd, 4, 1, 0, 0);
                drawCalls++;
            }
        }

        // 3. Clouds (volumetric 6-way lightmap)
        if (!cloudCmdList_.empty()) {
            vkCmdBindPipeline(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, cloudPipe_);
            vkCmdBindDescriptorSets(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, cloudLayout_, 1, 1, &frame.cloudSsboSet, 0, nullptr);
            for (const auto& cc : cloudCmdList_) {
                vkCmdBindDescriptorSets(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, cloudLayout_, 0, 1, &cc.texSet, 0, nullptr);
                vkCmdPushConstants(cmd, cloudLayout_, VK_SHADER_STAGE_VERTEX_BIT, 0, sizeof(uint32_t), &cc.dataIdx);
                vkCmdDraw(cmd, 4, 1, 0, 0);
                drawCalls++;
            }
        }

        // 4. Alpha sprites (sun rig, mist shafts, rain, splashes, snow, wind ribbons, dust)
        drawSpritesFiltered(false);

        vkCmdEndRenderPass(cmd);
    }

    // ---------------------------------------------------------
    // PASS 2: Compute Separable 9-Tap Gaussian Blur (1/4 res) + Luminance
    // ---------------------------------------------------------
    {
        uint32_t gx = (blurW_ + 15u) / 16u;
        uint32_t gy = (blurH_ + 15u) / 16u;
        float invBw = 1.0f / static_cast<float>(blurW_);
        float invBh = 1.0f / static_cast<float>(blurH_);

        vkCmdBindPipeline(cmd, VK_PIPELINE_BIND_POINT_COMPUTE, blurCompPipe_);

        auto dispatchBlur = [&](VkImage dstImg, VkDescriptorSet set, float dirX, float dirY, float step) {
            VkContext::transitionImageLayout(cmd, dstImg,
                                             VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_GENERAL,
                                             VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT | VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT,
                                             VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT,
                                             VK_ACCESS_SHADER_READ_BIT, VK_ACCESS_SHADER_WRITE_BIT, 1);
            BlurPushConstants bpc{invBw, invBh, dirX, dirY, step,
                                  static_cast<int32_t>(blurW_), static_cast<int32_t>(blurH_), 0.0f};
            vkCmdBindDescriptorSets(cmd, VK_PIPELINE_BIND_POINT_COMPUTE, blurCompLayoutPipe_, 0, 1, &set, 0, nullptr);
            vkCmdPushConstants(cmd, blurCompLayoutPipe_, VK_SHADER_STAGE_COMPUTE_BIT, 0, sizeof(bpc), &bpc);
            vkCmdDispatch(cmd, gx, gy, 1);
            VkContext::transitionImageLayout(cmd, dstImg,
                                             VK_IMAGE_LAYOUT_GENERAL, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL,
                                             VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT,
                                             VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT | VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT,
                                             VK_ACCESS_SHADER_WRITE_BIT, VK_ACCESS_SHADER_READ_BIT, 1);
        };

        // Cycle 1: H (scene -> A), V (A -> B)
        dispatchBlur(blurImgA_.image, blurSetH1_, invBw, 0.0f, 1.4f);
        dispatchBlur(blurImgB_.image, blurSetV1_, 0.0f, invBh, 1.4f);
        // Cycle 2: H (B -> A), V (A -> B)
        dispatchBlur(blurImgA_.image, blurSetH2_, invBw, 0.0f, 2.0f);
        dispatchBlur(blurImgB_.image, blurSetV2_, 0.0f, invBh, 2.0f);

        // GPU Luminance Reduction -> frame.lumBuf
        vkCmdBindPipeline(cmd, VK_PIPELINE_BIND_POINT_COMPUTE, lumCompPipe_);
        vkCmdBindDescriptorSets(cmd, VK_PIPELINE_BIND_POINT_COMPUTE, lumCompLayoutPipe_, 0, 1, &frame.lumCompSet, 0, nullptr);
        vkCmdDispatch(cmd, 1, 1, 1);

        VkBufferMemoryBarrier bb{};
        bb.sType = VK_STRUCTURE_TYPE_BUFFER_MEMORY_BARRIER;
        bb.srcAccessMask = VK_ACCESS_SHADER_WRITE_BIT;
        bb.dstAccessMask = VK_ACCESS_HOST_READ_BIT;
        bb.srcQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
        bb.dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
        bb.buffer = frame.lumBuf.buffer;
        bb.offset = 0;
        bb.size = frame.lumBuf.size;
        vkCmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT, VK_PIPELINE_STAGE_HOST_BIT,
                             0, 0, nullptr, 1, &bb, 0, nullptr);
    }

    // ---------------------------------------------------------
    // PASS 3: Present Composite (Edge Blur + Depth Blur) + Unified Liquid Glass
    // ---------------------------------------------------------
    {
        VkRenderPassBeginInfo rpbi{};
        rpbi.sType = VK_STRUCTURE_TYPE_RENDER_PASS_BEGIN_INFO;
        rpbi.renderPass = presentRenderPass_;
        rpbi.framebuffer = swapchainFbs_[imageIndex];
        rpbi.renderArea = {{0, 0}, ctx_.swapchainExtent};
        vkCmdBeginRenderPass(cmd, &rpbi, VK_SUBPASS_CONTENTS_INLINE);

        VkViewport vp{0.0f, 0.0f, static_cast<float>(ctx_.swapchainExtent.width),
                      static_cast<float>(ctx_.swapchainExtent.height), 0.0f, 1.0f};
        VkRect2D sc{{0, 0}, ctx_.swapchainExtent};
        vkCmdSetViewport(cmd, 0, 1, &vp);
        vkCmdSetScissor(cmd, 0, 1, &sc);

        CompositePushConstants cpc{};
        cpc.edgeTop = {snapWeather_.edgeTopHeight, snapWeather_.edgeTopIntensity, 0.0f, 0.0f};
        cpc.edgeBot = {snapWeather_.edgeBotHeight, snapWeather_.edgeBotIntensity, 0.0f, 0.0f};
        cpc.edgeTint = {snapWeather_.edgeTintR, snapWeather_.edgeTintG, snapWeather_.edgeTintB, snapWeather_.edgeTintA};
        vkCmdBindPipeline(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, compositePipe_);
        vkCmdBindDescriptorSets(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, compositeLayout_, 0, 1, &presentTexSet_, 0, nullptr);
        vkCmdPushConstants(cmd, compositeLayout_, VK_SHADER_STAGE_FRAGMENT_BIT, 0, sizeof(cpc), &cpc);
        vkCmdDraw(cmd, 3, 1, 0, 0);
        drawCalls++;

        // Cached-glyph Liquid Glass typography: Slot 1 (Top Subtitle) then Slot 0 (Hero Clock)
        bool boundClock = false;
        const uint32_t textOrder[MAX_TEXT_LAYERS] = {1u, 0u};
        for (uint32_t slot : textOrder) {
            const auto& tl = snapText_[slot];
            if (!tl.visible || tl.opacity <= 0.004f || tl.w <= 1.0f || tl.h <= 1.0f) continue;
            if (textMaskImg_[slot].view == VK_NULL_HANDLE) continue;
            if (!boundClock) {
                vkCmdBindPipeline(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, clockPipe_);
                boundClock = true;
            }
            ClockPushConstants clpc{};
            clpc.rect = {tl.x, tl.y, tl.w, tl.h};
            clpc.res_lum_str = {
                static_cast<float>(ctx_.swapchainExtent.width),
                static_cast<float>(ctx_.swapchainExtent.height),
                lastClockLum_,
                tl.overlayStrength
            };
            clpc.tint = {tl.r, tl.g, tl.b, tl.opacity};
            clpc.flags = {tl.glassRim ? 1.0f : 0.0f, tl.isDarkInk ? 1.0f : 0.0f, tl.refractionStrength, tl.shadowStrength};
            vkCmdBindDescriptorSets(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, clockLayout_, 0, 1, &textMaskSet_[slot], 0, nullptr);
            vkCmdPushConstants(cmd, clockLayout_, VK_SHADER_STAGE_VERTEX_BIT | VK_SHADER_STAGE_FRAGMENT_BIT,
                               0, sizeof(clpc), &clpc);
            vkCmdDraw(cmd, 4, 1, 0, 0);
            drawCalls++;
        }

        // Layer 0 surfaces (scrollable content cards, Home widgets, edit hint)
        if (layer0Count > 0) {
            GlassPushConstants gpc{
                static_cast<float>(ctx_.swapchainExtent.width),
                static_cast<float>(ctx_.swapchainExtent.height),
                0u, 0u
            };
            vkCmdBindPipeline(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, glassPipe_);
            vkCmdBindDescriptorSets(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, glassLayout_, 0, 1, &presentTexSet_, 0, nullptr);
            vkCmdBindDescriptorSets(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, glassLayout_, 1, 1, &frame.glassSsboSet, 0, nullptr);
            vkCmdPushConstants(cmd, glassLayout_, VK_SHADER_STAGE_VERTEX_BIT | VK_SHADER_STAGE_FRAGMENT_BIT,
                               0, sizeof(gpc), &gpc);
            vkCmdDraw(cmd, 4, layer0Count, 0, 0);
            drawCalls++;
        }

        // TRUE iOS 27 progressive blur + color gradient OVER scrolled content cards & BELOW chrome
        if (snapWeather_.edgeBotIntensity > 0.005f || snapWeather_.edgeTopIntensity > 0.005f) {
            vkCmdBindPipeline(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, edgeGradPipe_);
            vkCmdBindDescriptorSets(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, edgeGradLayout_, 0, 1, &depthScrimTexSet_, 0, nullptr);
            vkCmdPushConstants(cmd, edgeGradLayout_, VK_SHADER_STAGE_FRAGMENT_BIT, 0, sizeof(cpc), &cpc);
            vkCmdDraw(cmd, 3, 1, 0, 0);
            drawCalls++;
        }

        // Layer 1 surfaces (Chrome: crisp frosted navbar, FABs, compact PC pill ABOVE blur gradient)
        if (layer1Count > 0) {
            GlassPushConstants gpc{
                static_cast<float>(ctx_.swapchainExtent.width),
                static_cast<float>(ctx_.swapchainExtent.height),
                layer0Count, 0u
            };
            vkCmdBindPipeline(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, glassPipe_);
            vkCmdBindDescriptorSets(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, glassLayout_, 0, 1, &presentTexSet_, 0, nullptr);
            vkCmdBindDescriptorSets(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, glassLayout_, 1, 1, &frame.glassSsboSet, 0, nullptr);
            vkCmdPushConstants(cmd, glassLayout_, VK_SHADER_STAGE_VERTEX_BIT | VK_SHADER_STAGE_FRAGMENT_BIT,
                               0, sizeof(gpc), &gpc);
            vkCmdDraw(cmd, 4, layer1Count, 0, 0);
            drawCalls++;
        }

        // Full-screen iOS depth blur scrim (blurs weather + clock + content + chrome behind modals!)
        if (snapWeather_.depthBlur > 0.005f) {
            DepthScrimPushConstants dpc{{snapWeather_.depthBlur, 0.42f, 0.0f, 0.0f}};
            vkCmdBindPipeline(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, depthScrimPipe_);
            vkCmdBindDescriptorSets(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, depthScrimLayout_, 0, 1, &depthScrimTexSet_, 0, nullptr);
            vkCmdPushConstants(cmd, depthScrimLayout_, VK_SHADER_STAGE_FRAGMENT_BIT, 0, sizeof(dpc), &dpc);
            vkCmdDraw(cmd, 3, 1, 0, 0);
            drawCalls++;
        }

        // Layer 2 surfaces (Expanded PC Pill / Popups / Sheets / Lifted Drag crisp on top of depth blur!)
        if (layer2Count > 0) {
            GlassPushConstants gpc{
                static_cast<float>(ctx_.swapchainExtent.width),
                static_cast<float>(ctx_.swapchainExtent.height),
                layer0Count + layer1Count, 0u
            };
            vkCmdBindPipeline(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, glassPipe_);
            vkCmdBindDescriptorSets(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, glassLayout_, 0, 1, &presentTexSet_, 0, nullptr);
            vkCmdBindDescriptorSets(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, glassLayout_, 1, 1, &frame.glassSsboSet, 0, nullptr);
            vkCmdPushConstants(cmd, glassLayout_, VK_SHADER_STAGE_VERTEX_BIT | VK_SHADER_STAGE_FRAGMENT_BIT,
                               0, sizeof(gpc), &gpc);
            vkCmdDraw(cmd, 4, layer2Count, 0, 0);
            drawCalls++;
        }

        vkCmdEndRenderPass(cmd);
    }

    vkEndCommandBuffer(cmd);

    VkPipelineStageFlags waitStage = VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT;
    VkSubmitInfo si{};
    si.sType = VK_STRUCTURE_TYPE_SUBMIT_INFO;
    si.waitSemaphoreCount = 1;
    si.pWaitSemaphores = &frame.imageAvail;
    si.pWaitDstStageMask = &waitStage;
    si.commandBufferCount = 1;
    si.pCommandBuffers = &cmd;
    si.signalSemaphoreCount = 1;
    si.pSignalSemaphores = &frame.renderDone;

    VkResult subRes = vkQueueSubmit(ctx_.queue, 1, &si, frame.inFlight);
    if (subRes != VK_SUCCESS) {
        LOGE("vkQueueSubmit failed: %d", subRes);
        return false;
    }

    VkPresentInfoKHR pi{};
    pi.sType = VK_STRUCTURE_TYPE_PRESENT_INFO_KHR;
    pi.waitSemaphoreCount = 1;
    pi.pWaitSemaphores = &frame.renderDone;
    pi.swapchainCount = 1;
    pi.pSwapchains = &ctx_.swapchain;
    pi.pImageIndices = &imageIndex;

    VkResult presRes = vkQueuePresentKHR(ctx_.queue, &pi);
    currentFrame_ = (currentFrame_ + 1) % MAX_FRAMES_IN_FLIGHT;

    const auto frameEnd = std::chrono::steady_clock::now();
    float workMs = std::chrono::duration<float, std::milli>(frameEnd - frameStart).count();
    float instFps = (dtRaw > 0.0005f) ? std::clamp(1.0f / dtRaw, 1.0f, 120.0f) : 60.0f;
    smoothedFps_ = smoothedFps_ * 0.90f + instFps * 0.10f;
    smoothedMs_ = smoothedMs_ * 0.90f + workMs * 0.10f;
    lastDrawCalls_ = drawCalls;

    shared.setStats({smoothedFps_, smoothedMs_, lastDrawCalls_, lastAvgLum_, lastClockLum_});

    if (presRes == VK_ERROR_OUT_OF_DATE_KHR) {
        return false;
    }
    return true;
}

} // namespace fmvk
