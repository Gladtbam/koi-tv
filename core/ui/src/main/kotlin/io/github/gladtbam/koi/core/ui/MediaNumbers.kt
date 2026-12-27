package io.github.gladtbam.koi.core.ui

import java.util.Locale

/** 帧率、码率、文件大小这些数字的写法，和界面语言无关。 */
object MediaNumbers {

    /** 23.976025 写成 23.976，60.000004 写成 60。 */
    fun frameRate(value: Float): String =
        String.format(Locale.ROOT, "%.3f", value).trimEnd('0').trimEnd('.')

    /** 48000 写成 48 kHz，44100 写成 44.1 kHz。 */
    fun sampleRate(hz: Int): String = "${frameRate(hz / 1000f)} kHz"

    fun bitrate(bitsPerSecond: Long): String = bitrate(bitsPerSecond.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())

    fun bitrate(bitsPerSecond: Int): String = when {
        bitsPerSecond >= 1_000_000 -> String.format(Locale.ROOT, "%.1f Mbps", bitsPerSecond / 1_000_000.0)
        else -> "${bitsPerSecond / 1000} kbps"
    }

    /** 下载速度，比如 3.2 MB/s、640 KB/s。 */
    fun speed(bytesPerSecond: Long): String = "${size(bytesPerSecond)}/s"

    fun size(bytes: Long): String = when {
        bytes >= GIB -> String.format(Locale.ROOT, "%.2f GB", bytes.toDouble() / GIB)
        bytes >= MIB -> String.format(Locale.ROOT, "%.1f MB", bytes.toDouble() / MIB)
        else -> "${bytes / 1024} KB"
    }

    private const val MIB = 1024L * 1024
    private const val GIB = 1024L * MIB
}
