#include "sky_palette.h"
#include "vk_context.h"
#include "weather_renderer.h"
#include "weather_types.h"

#include <android/asset_manager.h>
#include <android/asset_manager_jni.h>
#include <android/bitmap.h>
#include <android/log.h>
#include <android/native_window_jni.h>
#include <jni.h>

#include <atomic>
#include <chrono>
#include <condition_variable>
#include <cstring>
#include <memory>
#include <mutex>
#include <string>
#include <thread>
#include <vector>

#define LOG_TAG "FouMacroVK"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace fmvk {

namespace {

std::string jstringToStd(JNIEnv* env, jstring js) {
    if (!js) return "";
    const char* utf = env->GetStringUTFChars(js, nullptr);
    if (!utf) return "";
    std::string out(utf);
    env->ReleaseStringUTFChars(js, utf);
    return out;
}

class EngineHost {
public:
    JavaVM* vm = nullptr;
    jclass engineClass = nullptr;
    jmethodID decodeMethod = nullptr;
    jobject assetManagerGlobal = nullptr;

    SkyPaletteEngine palette;
    SharedEngineState shared;

    void initJavaRefs(JNIEnv* env, jclass clazz, jobject assetMgr) {
        std::lock_guard<std::mutex> lk(mu_);
        env->GetJavaVM(&vm);
        if (engineClass) {
            env->DeleteGlobalRef(engineClass);
        }
        engineClass = static_cast<jclass>(env->NewGlobalRef(clazz));
        decodeMethod = env->GetStaticMethodID(
            engineClass,
            "decodeAssetBitmap",
            "(Landroid/content/res/AssetManager;Ljava/lang/String;)Landroid/graphics/Bitmap;"
        );
        if (!decodeMethod) {
            LOGE("Could not find decodeAssetBitmap static method!");
        }
        if (assetManagerGlobal) {
            env->DeleteGlobalRef(assetManagerGlobal);
        }
        assetManagerGlobal = env->NewGlobalRef(assetMgr);
    }

    void startThreadIfNeeded() {
        std::lock_guard<std::mutex> lk(mu_);
        if (running_) return;
        running_ = true;
        renderThread_ = std::thread([this]() { threadLoop(); });
    }

    void setSurface(ANativeWindow* window, uint32_t w, uint32_t h) {
        {
            std::lock_guard<std::mutex> lk(mu_);
            if (pendingWindow_) {
                ANativeWindow_release(pendingWindow_);
                pendingWindow_ = nullptr;
            }
            pendingWindow_ = window;
            pendingW_ = w;
            pendingH_ = h;
            surfaceChanged_ = true;
            surfaceCleared_ = (window == nullptr);
            cv_.notify_all();
        }
        startThreadIfNeeded();

        // If surface is being destroyed, wait until render thread releases swapchain cleanly
        if (window == nullptr) {
            std::unique_lock<std::mutex> lk(mu_);
            cvAck_.wait(lk, [this]() { return !running_ || !surfaceChanged_; });
        }
    }

    void resize(uint32_t w, uint32_t h) {
        std::lock_guard<std::mutex> lk(mu_);
        pendingW_ = w;
        pendingH_ = h;
        resizeDirty_ = true;
        cv_.notify_all();
    }

    void setAppPaused(bool paused) {
        std::lock_guard<std::mutex> lk(mu_);
        appPaused_ = paused;
        cv_.notify_all();
    }

    void wakeRenderThread() {
        std::lock_guard<std::mutex> lk(mu_);
        wakePending_ = true;
        cv_.notify_all();
    }

    void stop() {
        {
            std::lock_guard<std::mutex> lk(mu_);
            running_ = false;
            cv_.notify_all();
        }
        if (renderThread_.joinable()) {
            renderThread_.join();
        }
        std::lock_guard<std::mutex> lk(mu_);
        if (pendingWindow_) {
            ANativeWindow_release(pendingWindow_);
            pendingWindow_ = nullptr;
        }
    }

    std::string getGpuName() const {
        std::lock_guard<std::mutex> lk(mu_);
        return gpuName_;
    }

    bool decodeAssetRgba(JNIEnv* env, const std::string& path, DecodedImage& out) {
        if (!env || !engineClass || !decodeMethod || !assetManagerGlobal) return false;
        jstring jPath = env->NewStringUTF(path.c_str());
        jobject bmp = env->CallStaticObjectMethod(engineClass, decodeMethod, assetManagerGlobal, jPath);
        env->DeleteLocalRef(jPath);
        if (!bmp) return false;

        if (env->ExceptionCheck()) {
            env->ExceptionClear();
            env->DeleteLocalRef(bmp);
            return false;
        }

        AndroidBitmapInfo info{};
        if (AndroidBitmap_getInfo(env, bmp, &info) != ANDROID_BITMAP_RESULT_SUCCESS ||
            info.format != ANDROID_BITMAP_FORMAT_RGBA_8888) {
            LOGW("Unexpected bitmap format for %s (fmt=%d)", path.c_str(), info.format);
            env->DeleteLocalRef(bmp);
            return false;
        }

        void* pixels = nullptr;
        if (AndroidBitmap_lockPixels(env, bmp, &pixels) != ANDROID_BITMAP_RESULT_SUCCESS || !pixels) {
            env->DeleteLocalRef(bmp);
            return false;
        }

        out.width = info.width;
        out.height = info.height;
        size_t rowBytes = static_cast<size_t>(info.width) * 4u;
        out.rgba.resize(rowBytes * info.height);
        const uint8_t* src = static_cast<const uint8_t*>(pixels);
        for (uint32_t y = 0; y < info.height; ++y) {
            std::memcpy(out.rgba.data() + y * rowBytes, src + y * info.stride, rowBytes);
        }

        AndroidBitmap_unlockPixels(env, bmp);

        // Recycle Java Bitmap promptly to keep peak memory low on Galaxy Note 9 / low-RAM devices
        jclass bmpCls = env->GetObjectClass(bmp);
        jmethodID recycleMid = env->GetMethodID(bmpCls, "recycle", "()V");
        if (recycleMid) env->CallVoidMethod(bmp, recycleMid);
        env->DeleteLocalRef(bmpCls);
        env->DeleteLocalRef(bmp);
        return true;
    }

private:
    mutable std::mutex mu_;
    std::condition_variable cv_;
    std::condition_variable cvAck_;
    std::thread renderThread_;
    bool running_ = false;
    bool appPaused_ = false;
    bool surfaceChanged_ = false;
    bool surfaceCleared_ = false;
    bool resizeDirty_ = false;
    bool wakePending_ = false;
    ANativeWindow* pendingWindow_ = nullptr;
    uint32_t pendingW_ = 0;
    uint32_t pendingH_ = 0;
    std::string gpuName_ = "Initializing...";

    void threadLoop() {
        JNIEnv* env = nullptr;
        bool attached = false;
        if (vm && vm->AttachCurrentThread(&env, nullptr) == JNI_OK) {
            attached = true;
        } else {
            LOGE("Failed to attach render thread to JVM");
        }

        VkContext ctx;
        std::unique_ptr<WeatherRenderer> renderer;
        bool deviceReady = ctx.initDevice();
        if (deviceReady) {
            std::lock_guard<std::mutex> lk(mu_);
            gpuName_ = ctx.gpuName;
        } else {
            std::lock_guard<std::mutex> lk(mu_);
            gpuName_ = "Vulkan Init Failed";
        }

        ANativeWindow* activeWindow = nullptr;
        auto lastTime = std::chrono::steady_clock::now();

        while (true) {
            ANativeWindow* newWin = nullptr;
            uint32_t w = 0, h = 0;
            bool doSurfaceChange = false;
            bool doResize = false;
            bool paused = false;

            {
                std::unique_lock<std::mutex> lk(mu_);
                cv_.wait(lk, [this, &activeWindow]() {
                    return !running_ || surfaceChanged_ || (!appPaused_ && activeWindow != nullptr);
                });
                if (!running_) break;

                if (surfaceChanged_) {
                    doSurfaceChange = true;
                    newWin = pendingWindow_;
                    pendingWindow_ = nullptr;
                    w = pendingW_;
                    h = pendingH_;
                    surfaceChanged_ = false;
                    surfaceCleared_ = false;
                    resizeDirty_ = false;
                } else if (resizeDirty_) {
                    doResize = true;
                    w = pendingW_;
                    h = pendingH_;
                    resizeDirty_ = false;
                }
                paused = appPaused_;
            }

            if (doSurfaceChange) {
                if (activeWindow) {
                    if (ctx.device != VK_NULL_HANDLE) vkDeviceWaitIdle(ctx.device);
                    if (renderer) renderer->destroy();
                    ctx.destroySwapchain();
                    ctx.destroySurface();
                    ANativeWindow_release(activeWindow);
                    activeWindow = nullptr;
                }
                if (newWin && deviceReady) {
                    activeWindow = newWin;
                    if (ctx.createSurfaceAndSwapchain(activeWindow, w, h)) {
                        if (!renderer) {
                            renderer = std::make_unique<WeatherRenderer>(ctx, palette);
                        }
                        auto decoder = [this, env](const std::string& p, DecodedImage& out) -> bool {
                            return this->decodeAssetRgba(env, p, out);
                        };
                        if (!renderer->init(decoder)) {
                            LOGE("WeatherRenderer init failed");
                            renderer.reset();
                        }
                        lastTime = std::chrono::steady_clock::now();
                    } else {
                        LOGE("Failed creating swapchain on new surface");
                    }
                } else if (newWin) {
                    ANativeWindow_release(newWin);
                }
                {
                    std::lock_guard<std::mutex> lk(mu_);
                    cvAck_.notify_all();
                }
                continue;
            }

            if (paused || !activeWindow || !renderer || ctx.swapchain == VK_NULL_HANDLE) {
                continue;
            }

            if (doResize && w > 0 && h > 0) {
                if (ctx.recreateSwapchain(w, h)) {
                    renderer->resize(ctx.swapchainExtent.width, ctx.swapchainExtent.height);
                }
            }

            auto now = std::chrono::steady_clock::now();
            float dt = std::chrono::duration<float>(now - lastTime).count();
            lastTime = now;

            if (!renderer->renderFrame(dt, shared)) {
                uint32_t rw = static_cast<uint32_t>(std::max(1, ANativeWindow_getWidth(activeWindow)));
                uint32_t rh = static_cast<uint32_t>(std::max(1, ANativeWindow_getHeight(activeWindow)));
                if (ctx.recreateSwapchain(rw, rh)) {
                    renderer->resize(ctx.swapchainExtent.width, ctx.swapchainExtent.height);
                }
            }

            // Battery & thermal saver: when weather animations are off, throttle FPS sharply while idle
            // and wake up instantaneously (<1 ms) when the user scrolls or interacts.
            if (!shared.isEffectsEnabled()) {
                auto sleepDur = shared.isIdleLowPower()
                    ? std::chrono::milliseconds(160)
                    : std::chrono::milliseconds(30);
                std::unique_lock<std::mutex> lk(mu_);
                wakePending_ = false;
                cv_.wait_for(lk, sleepDur, [this]() {
                    return !running_ || surfaceChanged_ || appPaused_ || resizeDirty_ || wakePending_;
                });
                wakePending_ = false;
            }
        }

        if (ctx.device != VK_NULL_HANDLE) vkDeviceWaitIdle(ctx.device);
        if (renderer) renderer->destroy();
        renderer.reset();
        ctx.destroyDevice();
        if (activeWindow) {
            ANativeWindow_release(activeWindow);
            activeWindow = nullptr;
        }
        {
            std::lock_guard<std::mutex> lk(mu_);
            cvAck_.notify_all();
        }
        if (attached && vm) {
            vm->DetachCurrentThread();
        }
    }
};

EngineHost gHost;

} // namespace

} // namespace fmvk

extern "C" {

JNIEXPORT void JNICALL
Java_com_foumacro_mini_vk_VulkanWeatherEngine_nativeInit(
    JNIEnv* env, jclass clazz, jobject assetManager) {
    fmvk::gHost.initJavaRefs(env, clazz, assetManager);
}

JNIEXPORT void JNICALL
Java_com_foumacro_mini_vk_VulkanWeatherEngine_nativeClearPalettes(
    JNIEnv* /*env*/, jclass /*clazz*/) {
    fmvk::gHost.palette.clearTables();
}

JNIEXPORT void JNICALL
Java_com_foumacro_mini_vk_VulkanWeatherEngine_nativeAddPaletteTable(
    JNIEnv* env, jclass /*clazz*/, jstring jName, jfloatArray jData, jint stopCount) {
    std::string name = fmvk::jstringToStd(env, jName);
    if (name.empty() || !jData || stopCount <= 0) return;

    // 12 floats per stop: elev, isPM(0/1), top(3), mid(3), bot(3), midStop
    jsize len = env->GetArrayLength(jData);
    if (len < stopCount * 12) return;

    std::vector<float> buf(static_cast<size_t>(len));
    env->GetFloatArrayRegion(jData, 0, len, buf.data());

    std::vector<fmvk::PaletteStop> stops;
    stops.reserve(static_cast<size_t>(stopCount));
    for (int i = 0; i < stopCount; ++i) {
        const float* s = buf.data() + i * 12;
        fmvk::PaletteStop st;
        st.elevation = s[0];
        st.isPM = (s[1] > 0.5f);
        st.top[0] = s[2]; st.top[1] = s[3]; st.top[2] = s[4];
        st.mid[0] = s[5]; st.mid[1] = s[6]; st.mid[2] = s[7];
        st.bot[0] = s[8]; st.bot[1] = s[9]; st.bot[2] = s[10];
        st.midStop = s[11];
        stops.push_back(st);
    }
    fmvk::gHost.palette.addTable(name, std::move(stops));
}

JNIEXPORT void JNICALL
Java_com_foumacro_mini_vk_VulkanWeatherEngine_nativeSetSurface(
    JNIEnv* env, jclass /*clazz*/, jobject surface, jint width, jint height) {
    ANativeWindow* win = surface ? ANativeWindow_fromSurface(env, surface) : nullptr;
    fmvk::gHost.setSurface(win, static_cast<uint32_t>(std::max(0, width)),
                           static_cast<uint32_t>(std::max(0, height)));
}

JNIEXPORT void JNICALL
Java_com_foumacro_mini_vk_VulkanWeatherEngine_nativeResize(
    JNIEnv* /*env*/, jclass /*clazz*/, jint width, jint height) {
    fmvk::gHost.resize(static_cast<uint32_t>(std::max(1, width)),
                       static_cast<uint32_t>(std::max(1, height)));
}

JNIEXPORT void JNICALL
Java_com_foumacro_mini_vk_VulkanWeatherEngine_nativeSetPaused(
    JNIEnv* /*env*/, jclass /*clazz*/, jboolean paused) {
    fmvk::gHost.shared.setPaused(paused == JNI_TRUE);
}

JNIEXPORT void JNICALL
Java_com_foumacro_mini_vk_VulkanWeatherEngine_nativeSetAppPaused(
    JNIEnv* /*env*/, jclass /*clazz*/, jboolean paused) {
    fmvk::gHost.setAppPaused(paused == JNI_TRUE);
}

JNIEXPORT void JNICALL
Java_com_foumacro_mini_vk_VulkanWeatherEngine_nativeSetWeatherEffectsEnabled(
    JNIEnv* /*env*/, jclass /*clazz*/, jboolean enabled) {
    fmvk::gHost.shared.setEffectsEnabled(enabled == JNI_TRUE);
    fmvk::gHost.wakeRenderThread();
}

JNIEXPORT void JNICALL
Java_com_foumacro_mini_vk_VulkanWeatherEngine_nativeSetWeatherState(
    JNIEnv* env, jclass /*clazz*/, jstring jBiome, jstring jGameTime,
    jfloat solarElevOverride, jstring jCloudRegime) {
    fmvk::gHost.shared.setWeather(
        fmvk::jstringToStd(env, jBiome),
        fmvk::jstringToStd(env, jGameTime),
        solarElevOverride,
        fmvk::jstringToStd(env, jCloudRegime)
    );
    fmvk::gHost.wakeRenderThread();
}

JNIEXPORT void JNICALL
Java_com_foumacro_mini_vk_VulkanWeatherEngine_nativeSetDepthBlur(
    JNIEnv* /*env*/, jclass /*clazz*/, jfloat amount) {
    fmvk::gHost.shared.setDepthBlur(amount);
    fmvk::gHost.wakeRenderThread();
}

JNIEXPORT void JNICALL
Java_com_foumacro_mini_vk_VulkanWeatherEngine_nativeSetEdgeBlur(
    JNIEnv* /*env*/, jclass /*clazz*/,
    jfloat topH, jfloat topInt, jfloat botH, jfloat botInt,
    jfloat tr, jfloat tg, jfloat tb, jfloat ta) {
    fmvk::gHost.shared.setEdgeBlur(topH, topInt, botH, botInt, tr, tg, tb, ta);
    fmvk::gHost.wakeRenderThread();
}

JNIEXPORT void JNICALL
Java_com_foumacro_mini_vk_VulkanWeatherEngine_nativeSetGlassSurfaces(
    JNIEnv* env, jclass /*clazz*/, jfloatArray jPacked, jint count) {
    if (count <= 0 || !jPacked) {
        if (fmvk::gHost.shared.setGlassSurfaces(nullptr, 0)) {
            fmvk::gHost.wakeRenderThread();
        }
        return;
    }
    size_t n = std::min<size_t>(static_cast<size_t>(count), fmvk::MAX_GLASS_SURFACES);
    jsize len = env->GetArrayLength(jPacked);
    if (static_cast<size_t>(len) < n * fmvk::GLASS_FLOATS_PER_SURFACE) return;

    fmvk::GlassSurface local[fmvk::MAX_GLASS_SURFACES];
    env->GetFloatArrayRegion(jPacked, 0, static_cast<jsize>(n * fmvk::GLASS_FLOATS_PER_SURFACE),
                             reinterpret_cast<jfloat*>(local));
    if (fmvk::gHost.shared.setGlassSurfaces(local, n)) {
        fmvk::gHost.wakeRenderThread();
    }
}

JNIEXPORT void JNICALL
Java_com_foumacro_mini_vk_VulkanWeatherEngine_nativeSetTextLayerParams(
    JNIEnv* /*env*/, jclass /*clazz*/,
    jint slot,
    jfloat x, jfloat y, jfloat w, jfloat h,
    jfloat r, jfloat g, jfloat b, jfloat opacity,
    jfloat overlayStrength, jboolean glassRim, jboolean isDarkInk,
    jfloat refractionStrength, jfloat shadowStrength, jboolean visible) {
    if (slot < 0 || static_cast<uint32_t>(slot) >= fmvk::MAX_TEXT_LAYERS) return;
    fmvk::TextLayerState st;
    st.x = x; st.y = y; st.w = w; st.h = h;
    st.r = r; st.g = g; st.b = b; st.opacity = opacity;
    st.overlayStrength = overlayStrength;
    st.glassRim = (glassRim == JNI_TRUE);
    st.isDarkInk = (isDarkInk == JNI_TRUE);
    st.refractionStrength = refractionStrength;
    st.shadowStrength = shadowStrength;
    st.visible = (visible == JNI_TRUE);
    fmvk::gHost.shared.setTextLayerParams(static_cast<uint32_t>(slot), st);
    fmvk::gHost.wakeRenderThread();
}

JNIEXPORT void JNICALL
Java_com_foumacro_mini_vk_VulkanWeatherEngine_nativeUploadTextMask(
    JNIEnv* env, jclass /*clazz*/, jint slot, jobject bitmap) {
    if (slot < 0 || static_cast<uint32_t>(slot) >= fmvk::MAX_TEXT_LAYERS || !bitmap) return;

    AndroidBitmapInfo info{};
    if (AndroidBitmap_getInfo(env, bitmap, &info) != ANDROID_BITMAP_RESULT_SUCCESS ||
        info.format != ANDROID_BITMAP_FORMAT_RGBA_8888 || info.width == 0 || info.height == 0) {
        return;
    }

    void* pixels = nullptr;
    if (AndroidBitmap_lockPixels(env, bitmap, &pixels) != ANDROID_BITMAP_RESULT_SUCCESS || !pixels) {
        return;
    }

    size_t rowBytes = static_cast<size_t>(info.width) * 4u;
    std::vector<uint8_t> copy(rowBytes * info.height);
    const uint8_t* src = static_cast<const uint8_t*>(pixels);
    for (uint32_t y = 0; y < info.height; ++y) {
        std::memcpy(copy.data() + y * rowBytes, src + y * info.stride, rowBytes);
    }
    AndroidBitmap_unlockPixels(env, bitmap);

    fmvk::gHost.shared.queueTextMaskUpload(static_cast<uint32_t>(slot), std::move(copy), info.width, info.height);
    fmvk::gHost.wakeRenderThread();
}

JNIEXPORT void JNICALL
Java_com_foumacro_mini_vk_VulkanWeatherEngine_nativeGetStats(
    JNIEnv* env, jclass /*clazz*/, jfloatArray jOut5) {
    if (!jOut5 || env->GetArrayLength(jOut5) < 5) return;
    fmvk::FrameStats st = fmvk::gHost.shared.getStats();
    float arr[5] = {st.fps, st.frameMs, static_cast<float>(st.drawCalls), st.avgLum, st.clockLum};
    env->SetFloatArrayRegion(jOut5, 0, 5, arr);
}

JNIEXPORT jstring JNICALL
Java_com_foumacro_mini_vk_VulkanWeatherEngine_nativeGetGpuName(
    JNIEnv* env, jclass /*clazz*/) {
    std::string name = fmvk::gHost.getGpuName();
    return env->NewStringUTF(name.c_str());
}

JNIEXPORT void JNICALL
Java_com_foumacro_mini_vk_VulkanWeatherEngine_nativeDestroy(
    JNIEnv* /*env*/, jclass /*clazz*/) {
    fmvk::gHost.stop();
}

} // extern "C"
