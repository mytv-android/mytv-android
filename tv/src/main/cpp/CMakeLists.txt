cmake_minimum_required(VERSION 3.22.1)

project("mytv_video_enhancement")

set(CMAKE_CXX_STANDARD 17)
set(NCNN_ROOT "${CMAKE_CURRENT_SOURCE_DIR}/third_party/ncnn")

add_library(ncnn SHARED IMPORTED)
set_target_properties(ncnn PROPERTIES
    IMPORTED_LOCATION "${CMAKE_CURRENT_SOURCE_DIR}/../jniLibs/${ANDROID_ABI}/libncnn.so"
    INTERFACE_INCLUDE_DIRECTORIES "${NCNN_ROOT}/include"
)

find_library(log-lib log)
find_library(android-lib android)

add_library(${CMAKE_PROJECT_NAME} SHARED
    video_enhancement_jni.cpp
)

target_include_directories(${CMAKE_PROJECT_NAME} PRIVATE
    "${NCNN_ROOT}/include"
)

target_link_libraries(${CMAKE_PROJECT_NAME}
    ncnn
    ${log-lib}
    ${android-lib}
)
