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
    // 上限给得很大时也不用满：整机的内存还要留给解码器和系统
    val cap = when (this) {
        DeviceTier.HIGH -> 192
        DeviceTier.MID -> 128
        DeviceTier.LOW -> 64
    }
    val max = rounded(minOf(cap, memoryClass / 2, memoryClass - RESERVED_MB))
    val large = rounded((auto + max) / 2)
    return buildMap {
        put(BufferSize.AUTO, auto)
        if (large - auto >= WORTHWHILE_MB) put(BufferSize.LARGE, large)
        if (max - auto >= WORTHWHILE_MB) put(BufferSize.MAX, max)
    }
}

private fun rounded(megabytes: Int): Int = megabytes / ROUND_MB * ROUND_MB
