package io.github.gladtbam.koi.player.engine

import android.app.ActivityManager
import android.content.Context
import android.os.Build

/**
 * 设备档位。界面动画、图片尺寸、字幕渲染分辨率和缓冲大小都按它统一调整。
 *
 * 目前只看内存和 ABI；以后再加入 GPU 和芯片型号。
 */
enum class DeviceTier {
    HIGH,
    MID,
    LOW,
    ;

    companion object {
        private const val GIB = 1024L * 1024 * 1024

        /**
         * 系统报告的总内存比标称值小：2 GB 的盒子约报 1.8 GiB，4 GB 的约报 3.7 GiB，
         * 所以阈值取在两档之间。
         */
        private const val LOW_RAM_BELOW = 5 * GIB / 2 // 2.5 GiB
        private const val HIGH_RAM_FROM = 7 * GIB / 2 // 3.5 GiB

        fun classify(totalRamBytes: Long, isLowRamDevice: Boolean, supports64Bit: Boolean): DeviceTier =
            when {
                // 32 位系统的盒子（如 S905X 一类）libass 没有 NEON 汇编优化，直接归入低档
                isLowRamDevice || !supports64Bit || totalRamBytes < LOW_RAM_BELOW -> LOW
                totalRamBytes >= HIGH_RAM_FROM -> HIGH
                else -> MID
            }

        fun detect(context: Context): DeviceTier {
            val activityManager = context.getSystemService(ActivityManager::class.java)
            val memoryInfo = ActivityManager.MemoryInfo().also(activityManager::getMemoryInfo)
            return classify(
                totalRamBytes = memoryInfo.totalMem,
                isLowRamDevice = activityManager.isLowRamDevice,
                supports64Bit = Build.SUPPORTED_64_BIT_ABIS.isNotEmpty(),
            )
        }
    }
}
