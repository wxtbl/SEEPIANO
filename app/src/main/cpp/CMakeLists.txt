cmake_minimum_required(VERSION 3.22.1)
project(midi_waterfall_native LANGUAGES C)

add_library(midi_waterfall_native SHARED
    mw_audio.c
    tsf_impl.c
    miniaudio_impl.c
    mw_jni.c
)

target_include_directories(midi_waterfall_native PRIVATE
    "${CMAKE_CURRENT_SOURCE_DIR}"
    "${CMAKE_CURRENT_SOURCE_DIR}/third_party"
)

target_compile_options(midi_waterfall_native PRIVATE
    -O3
    -Wall
    -Wno-unused-function
)

find_library(log-lib log)
target_link_libraries(midi_waterfall_native PRIVATE ${log-lib} m)
