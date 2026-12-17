# Jellyfin SDK 通过 kotlin-logging 打日志。kotlin-logging 自带 slf4j 的适配代码，但应用不带 slf4j，
# 而是在创建 SDK 前把它切到 Android 系统日志（见 KoiJellyfin），这部分代码永远不会执行。
-dontwarn org.slf4j.**
