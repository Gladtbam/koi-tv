package io.github.gladtbam.koi.player.engine

import android.app.ActivityManager
import android.content.Context
import io.github.gladtbam.koi.core.model.BufferSize

/** 缓冲以外的东西最多要用这么多 Java 内存：应用自己约 30 MB、留着的字幕字体最多 32 MB、提前读的下一集 12 MB、解码器的输入。 */
private const val RESERVED_MB = 96

/** 比自动多不到这么多的不单独列出来，选了也感觉不到。 */
private const val WORTHWHILE_MB = 16

/** 取整到这个数的倍数，设置里写着好看。 */
private const val ROUND_MB = 8

/** 每一档的播放缓冲在这台设备上是多少 MB，从小到大。内存不够、和自动差不多的档不在里面。 */
fun DeviceTier.bufferSizes(context: Context): Map<BufferSize, Int> =
    bufferSizes(context.getSystemService(ActivityManager::class.java).memoryClass)

/**
 * 同上，[memoryClass] 是系统给每个应用的 Java 内存上限（MB）。缓冲是播放器在 Java 内存里分的一块块数组，
 * 播放中一直占着，所以最大的一档也只用一半，还要给别的留出 [RESERVED_MB]：上限 96、128 MB 的盒子只有自动。
 */
internal fun DeviceTier.bufferSizes(memoryClass: Int): Map<BufferSize, Int> {
    val auto = bufferMegabytes(memoryClass)
    val max = maxBufferMegabytes(memoryClass)
    val large = rounded((auto + max) / 2)
    return buildMap {
        put(BufferSize.AUTO, auto)
        if (large - auto >= WORTHWHILE_MB) put(BufferSize.LARGE, large)
        if (max - auto >= WORTHWHILE_MB) put(BufferSize.MAX, max)
    }
}

/**
 * 选了 [chosen] 时播放器的缓冲一共占多少 MB，包括留着的播过的画面（见 [BackBuffer]）。
 * 内存够时为播过的多给一半；内存小的盒子不多占，从缓冲里分。
 */
internal fun DeviceTier.totalBufferMegabytes(chosen: BufferSize, memoryClass: Int): Int {
    val sizes = bufferSizes(memoryClass)
    val ahead = sizes[chosen] ?: sizes.getValue(BufferSize.AUTO)
    return ahead + (maxBufferMegabytes(memoryClass) - ahead).coerceIn(0, ahead / 2)
}

/**
 * 音频和视频在文件里离得很远、照 [totalBufferMegabytes] 放不下时，缓冲最多可以占多少 MB，见 [KoiLoadControl]。
 * 只有这种文件才用得到，所以不看设备的档位，给别的留出 [RESERVED_MB] 就行；内存小的盒子没有富余。
 */
internal fun DeviceTier.overflowMegabytes(chosen: BufferSize, memoryClass: Int): Int =
    maxOf(totalBufferMegabytes(chosen, memoryClass), minOf(memoryClass / 2, memoryClass - RESERVED_MB))

/** 播放器的缓冲最多占多少 MB。上限给得很大时也不用满：整机的内存还要留给解码器和系统。 */
private fun DeviceTier.maxBufferMegabytes(memoryClass: Int): Int {
    val cap = when (this) {
        DeviceTier.HIGH -> 192
        DeviceTier.MID -> 128
        DeviceTier.LOW -> 64
    }
    return rounded(minOf(cap, memoryClass / 2, memoryClass - RESERVED_MB))
}

private fun rounded(megabytes: Int): Int = megabytes / ROUND_MB * ROUND_MB
