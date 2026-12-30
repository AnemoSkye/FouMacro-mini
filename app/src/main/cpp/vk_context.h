#pragma once

#include <vulkan/vulkan.h>
#include <android/native_window.h>

#include <cstdint>
#include <string>
#include <vector>

namespace fmvk {

struct AllocatedBuffer {
    VkBuffer buffer = VK_NULL_HANDLE;
    VkDeviceMemory memory = VK_NULL_HANDLE;
    void* mapped = nullptr;
    VkDeviceSize size = 0;
};

struct AllocatedImage {
    VkImage image = VK_NULL_HANDLE;
    VkDeviceMemory memory = VK_NULL_HANDLE;
    VkImageView view = VK_NULL_HANDLE;
    uint32_t width = 0;
    uint32_t height = 0;
    uint32_t mipLevels = 1;
    VkFormat format = VK_FORMAT_R8G8B8A8_UNORM;
};

class VkContext {
public:
    VkInstance instance = VK_NULL_HANDLE;
    VkPhysicalDevice physicalDevice = VK_NULL_HANDLE;
    VkDevice device = VK_NULL_HANDLE;
    VkQueue queue = VK_NULL_HANDLE;
    uint32_t queueFamilyIndex = 0;
    VkCommandPool uploadCmdPool = VK_NULL_HANDLE;
    std::string gpuName = "Unknown GPU";

    VkSurfaceKHR surface = VK_NULL_HANDLE;
    VkSwapchainKHR swapchain = VK_NULL_HANDLE;
    VkFormat swapchainFormat = VK_FORMAT_R8G8B8A8_UNORM;
    VkExtent2D swapchainExtent = {0, 0};
    std::vector<VkImage> swapchainImages;
    std::vector<VkImageView> swapchainViews;

    VkSampler linearClamp = VK_NULL_HANDLE;
    VkSampler linearRepeatX = VK_NULL_HANDLE;
    VkSampler linearMipClamp = VK_NULL_HANDLE;
    VkSampler linearMipRepeatX = VK_NULL_HANDLE;

    bool initDevice();
    void destroyDevice();

    bool createSurfaceAndSwapchain(ANativeWindow* window, uint32_t reqW, uint32_t reqH);
    bool recreateSwapchain(uint32_t reqW, uint32_t reqH);
    void destroySwapchain();
    void destroySurface();

    uint32_t findMemoryType(uint32_t typeFilter, VkMemoryPropertyFlags props) const;

    bool createBuffer(VkDeviceSize size, VkBufferUsageFlags usage,
                      VkMemoryPropertyFlags memProps, AllocatedBuffer& out,
                      bool persistentlyMap = false) const;
    void destroyBuffer(AllocatedBuffer& buf) const;

    bool createImage(uint32_t width, uint32_t height, uint32_t mipLevels,
                     VkFormat format, VkImageUsageFlags usage, AllocatedImage& out) const;
    void destroyImage(AllocatedImage& img) const;

    bool uploadTextureRgba(const uint8_t* pixels, uint32_t width, uint32_t height,
                           bool generateMips, AllocatedImage& out) const;

    VkCommandBuffer beginSingleTimeCommands() const;
    void endSingleTimeCommands(VkCommandBuffer cmd) const;

    static void transitionImageLayout(VkCommandBuffer cmd, VkImage image,
                                      VkImageLayout oldLayout, VkImageLayout newLayout,
                                      VkPipelineStageFlags srcStage, VkPipelineStageFlags dstStage,
                                      VkAccessFlags srcAccess, VkAccessFlags dstAccess,
                                      uint32_t mipLevels = 1);

    VkShaderModule createShaderModule(const uint8_t* code, size_t sizeBytes) const;

private:
    bool createSamplers();
    void destroySamplers();
    bool createSwapchainInternal(uint32_t reqW, uint32_t reqH);
    bool supportsLinearBlit(VkFormat format) const;
};

} // namespace fmvk
