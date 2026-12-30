cmake_minimum_required(VERSION 3.22.1)
project(foumacro_vk LANGUAGES CXX)

set_property(GLOBAL PROPERTY JOB_POOLS one_job=1)
set(CMAKE_JOB_POOL_COMPILE one_job)
set(CMAKE_JOB_POOL_LINK one_job)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# Locate glslc from NDK shader-tools or PATH
set(GLSLC_CANDIDATES
    "${ANDROID_NDK}/shader-tools/windows-x86_64/glslc.exe"
    "${ANDROID_NDK}/shader-tools/linux-x86_64/glslc"
    "${ANDROID_NDK}/shader-tools/darwin-x86_64/glslc"
)

set(GLSLC_EXE "")
foreach(CAND IN LISTS GLSLC_CANDIDATES)
    if(EXISTS "${CAND}")
        set(GLSLC_EXE "${CAND}")
        break()
    endif()
endforeach()

if(NOT GLSLC_EXE)
    find_program(GLSLC_EXE glslc)
endif()

if(NOT GLSLC_EXE)
    message(FATAL_ERROR "Could not locate glslc shader compiler in ANDROID_NDK (${ANDROID_NDK}) or PATH")
endif()

message(STATUS "Using glslc: ${GLSLC_EXE}")

set(SHADER_DIR "${CMAKE_CURRENT_SOURCE_DIR}/shaders")
set(SPV_DIR "${CMAKE_CURRENT_BINARY_DIR}/spv")
set(GEN_DIR "${CMAKE_CURRENT_BINARY_DIR}/generated")
file(MAKE_DIRECTORY "${SPV_DIR}")
file(MAKE_DIRECTORY "${GEN_DIR}")

set(SHADER_FILES
    "fullscreen.vert"
    "sky.frag"
    "cloud.vert"
    "cloud.frag"
    "moon.vert"
    "moon.frag"
    "sprite_instanced.vert"
    "sprite_instanced.frag"
    "blur_sep.comp"
    "luminance.comp"
    "present_composite.frag"
    "edge_gradient.frag"
    "depth_scrim.frag"
    "liquid_clock.vert"
    "liquid_clock.frag"
    "liquid_glass.vert"
    "liquid_glass.frag"
)

set(EMBED_SCRIPT "${CMAKE_CURRENT_SOURCE_DIR}/cmake/embed_spv.cmake")
set(GENERATED_HEADERS "")

foreach(SHADER IN LISTS SHADER_FILES)
    set(SRC_PATH "${SHADER_DIR}/${SHADER}")
    string(REPLACE "." "_" SANITIZED "${SHADER}")
    set(SPV_PATH "${SPV_DIR}/${SHADER}.spv")
    set(HDR_PATH "${GEN_DIR}/spv_${SANITIZED}.h")
    set(VAR_NAME "spv_${SANITIZED}")

    add_custom_command(
        OUTPUT "${HDR_PATH}"
        COMMAND "${GLSLC_EXE}" --target-env=vulkan1.1 -O "${SRC_PATH}" -o "${SPV_PATH}"
        COMMAND "${CMAKE_COMMAND}"
            "-DIN_SPV=${SPV_PATH}"
            "-DOUT_HDR=${HDR_PATH}"
            "-DVAR_NAME=${VAR_NAME}"
            -P "${EMBED_SCRIPT}"
        DEPENDS "${SRC_PATH}" "${EMBED_SCRIPT}"
        COMMENT "Compiling shader ${SHADER} -> ${HDR_PATH}"
        VERBATIM
    )
    list(APPEND GENERATED_HEADERS "${HDR_PATH}")
endforeach()

add_library(foumacro_vk SHARED
    vk_context.cpp
    sky_palette.cpp
    weather_renderer.cpp
    jni_bridge.cpp
    ${GENERATED_HEADERS}
)

target_compile_definitions(foumacro_vk PRIVATE VK_USE_PLATFORM_ANDROID_KHR=1)

target_include_directories(foumacro_vk PRIVATE
    "${CMAKE_CURRENT_SOURCE_DIR}"
    "${GEN_DIR}"
)

target_link_libraries(foumacro_vk
    vulkan
    android
    log
    jnigraphics
)
