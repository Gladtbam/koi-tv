# libkoiass.so：libass-android 没有提供、Koi 直接用的 libass 功能。
# - koi_ass_messages.c：Koi 自己的消息回调。消息照旧写进日志，另外记下 libass 选字体的结果，
#   播放信息里据此列出哪些字体用了替代字体。
# - koi_ass_events.c：列出字幕轨里每句对白的时间，跳到上一句、下一句字幕时用。
# - koi_ass_oversized.c：去掉大得离谱的字幕，画它会用光内存。
# - koi_ass_renderer.c：画面放大、有一部分在屏幕外时设置渲染器的边距；放大缩小对白。
# - koi_storage_signal.c：和字幕无关。缓冲放在 U 盘上时，拔盘不让系统结束应用。
# libass.so 由 libass-android 打包，运行时用 dlopen 找到它，编译时不链接。
cmake_minimum_required(VERSION 3.21.0 FATAL_ERROR)

project(koiass C)

find_library(android_log_lib log)

add_library(koiass SHARED koi_ass_events.c koi_ass_messages.c koi_ass_oversized.c koi_ass_renderer.c
        koi_storage_signal.c)
set_target_properties(koiass PROPERTIES C_VISIBILITY_PRESET hidden)
target_link_libraries(koiass PRIVATE ${android_log_lib} dl)
