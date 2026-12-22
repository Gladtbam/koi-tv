# 把 build-ffmpeg.sh 编出的 FFmpeg 静态库、Media3 的 JNI 胶水代码（音频）和 Koi 的视频解码、AC-3 编码代码
# 链接成 libffmpegJNI.so。
# 改写自 Media3 1.11.1 libraries/decoder_ffmpeg/src/main/jni/CMakeLists.txt（Apache-2.0）。
cmake_minimum_required(VERSION 3.21.0 FATAL_ERROR)

set(CMAKE_CXX_STANDARD 11)

project(libffmpegJNI C CXX)

if(NOT DEFINED FFMPEG_DIR)
    message(FATAL_ERROR "没有传入 FFMPEG_DIR")
endif()
set(ffmpeg_abi_dir "${FFMPEG_DIR}/${ANDROID_ABI}")
if(NOT EXISTS "${ffmpeg_abi_dir}/lib/libavcodec.a")
    message(FATAL_ERROR "找不到 ${ANDROID_ABI} 的 FFmpeg 静态库，先运行 ./gradlew :player:ffmpeg:buildFfmpeg")
endif()

foreach(ffmpeg_lib avutil swresample avcodec)
    add_library(${ffmpeg_lib} STATIC IMPORTED)
    set_target_properties(${ffmpeg_lib} PROPERTIES
                          IMPORTED_LOCATION "${ffmpeg_abi_dir}/lib/lib${ffmpeg_lib}.a")
endforeach()

find_library(android_log_lib log)

add_library(ffmpegJNI SHARED ffmpeg_jni.cc koi_ac3_encoder.cc koi_ffmpeg_video.cc)
# 每帧都要把高位深画面转成 8 位，调试版也要优化，不然就跟不上
set_source_files_properties(koi_ffmpeg_video.cc PROPERTIES COMPILE_OPTIONS "-O3")
target_include_directories(ffmpegJNI PRIVATE "${ffmpeg_abi_dir}/include")
set_target_properties(ffmpegJNI PROPERTIES
                      CXX_VISIBILITY_PRESET hidden
                      VISIBILITY_INLINES_HIDDEN ON)
target_link_libraries(ffmpegJNI
                      PRIVATE android
                      PRIVATE swresample
                      PRIVATE avcodec
                      PRIVATE avutil
                      PRIVATE ${android_log_lib})
# 不导出 FFmpeg 的符号，只留 JNI_OnLoad 和 Koi 的 JNI 函数
target_link_options(ffmpegJNI PRIVATE "-Wl,--exclude-libs,ALL")
if(ANDROID_ABI STREQUAL "arm64-v8a")
    target_link_options(ffmpegJNI PRIVATE "-Wl,-Bsymbolic")
endif()
