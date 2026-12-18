# libkoiass.so：Koi 自己的 libass 消息回调。消息照旧写进日志，另外记下 libass 选字体的结果，
# 播放信息里据此列出哪些字体用了替代字体。
# libass.so 由 libass-android 打包，运行时用 dlopen 找到它，编译时不链接。
cmake_minimum_required(VERSION 3.21.0 FATAL_ERROR)

project(koiass C)

find_library(android_log_lib log)

add_library(koiass SHARED koi_ass_messages.c)
set_target_properties(koiass PROPERTIES C_VISIBILITY_PRESET hidden)
target_link_libraries(koiass PRIVATE ${android_log_lib} dl)
