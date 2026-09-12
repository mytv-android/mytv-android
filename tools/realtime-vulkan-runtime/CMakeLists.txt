cmake_minimum_required(VERSION 3.22.1)

project(mytv_realtime_vulkan_enhancement)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

set(
    REALTIME_BRIDGE_NAME
    mytv_realtime_vulkan_enhancement
    CACHE STRING "Output library basename without lib prefix or .so suffix"
)

if (NOT DEFINED NCNN_ROOT)
    message(FATAL_ERROR "NCNN_ROOT must point to the extracted ncnn Android package")
endif()

set(NCNN_ABI_ROOT "${NCNN_ROOT}/${ANDROID_ABI}")
set(NCNN_INCLUDE_DIR "${NCNN_ABI_ROOT}/include")
set(NCNN_LIBRARY "${NCNN_ABI_ROOT}/lib/libncnn.so")

if (NOT EXISTS "${NCNN_INCLUDE_DIR}/ncnn/net.h")
    message(FATAL_ERROR "ncnn headers were not found at ${NCNN_INCLUDE_DIR}")
endif()
if (NOT EXISTS "${NCNN_LIBRARY}")
    message(FATAL_ERROR "libncnn.so was not found at ${NCNN_LIBRARY}")
endif()

add_library(ncnn SHARED IMPORTED)
set_target_properties(ncnn PROPERTIES
    IMPORTED_LOCATION "${NCNN_LIBRARY}"
    INTERFACE_INCLUDE_DIRECTORIES "${NCNN_INCLUDE_DIR}"
)

function(realtime_add_shader SHADER_SOURCE)
    get_filename_component(SHADER_NAME "${SHADER_SOURCE}" NAME_WE)
    set(SHADER_HEADER "${CMAKE_CURRENT_BINARY_DIR}/${SHADER_NAME}.comp.hex.h")
    add_custom_command(
        OUTPUT "${SHADER_HEADER}"
        COMMAND "${CMAKE_COMMAND}"
            "-DSHADER_SRC=${CMAKE_CURRENT_SOURCE_DIR}/${SHADER_SOURCE}"
            "-DSHADER_COMP_HEADER=${SHADER_HEADER}"
            -P "${CMAKE_CURRENT_SOURCE_DIR}/generate_shader_comp_header.cmake"
        DEPENDS
            "${CMAKE_CURRENT_SOURCE_DIR}/${SHADER_SOURCE}"
            "${CMAKE_CURRENT_SOURCE_DIR}/generate_shader_comp_header.cmake"
        VERBATIM
    )
    set(REALTIME_SHADER_HEADERS ${REALTIME_SHADER_HEADERS} "${SHADER_HEADER}" PARENT_SCOPE)
endfunction()

realtime_add_shader(warp.comp)
realtime_add_shader(warp_pack4.comp)
realtime_add_shader(warp_pack8.comp)

find_library(LOG_LIBRARY log)
find_library(ANDROID_LIBRARY android)
find_library(DL_LIBRARY dl)
find_library(CXX_SHARED_LIBRARY c++_shared)

add_library(mytv_realtime_vulkan_enhancement SHARED
    realtime_vulkan_enhancement_jni.cpp
    warp.cpp
    ${REALTIME_SHADER_HEADERS}
)

target_include_directories(mytv_realtime_vulkan_enhancement PRIVATE
    "${NCNN_INCLUDE_DIR}"
    "${CMAKE_CURRENT_BINARY_DIR}"
)

target_compile_definitions(mytv_realtime_vulkan_enhancement PRIVATE
    NCNN_VULKAN=1
)

target_compile_options(mytv_realtime_vulkan_enhancement PRIVATE
    -fno-rtti
    -fno-exceptions
)

target_link_libraries(mytv_realtime_vulkan_enhancement
    ncnn
    ${LOG_LIBRARY}
    ${ANDROID_LIBRARY}
    ${DL_LIBRARY}
    ${CXX_SHARED_LIBRARY}
)

set_target_properties(mytv_realtime_vulkan_enhancement PROPERTIES
    OUTPUT_NAME "${REALTIME_BRIDGE_NAME}"
)
