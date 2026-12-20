package io.github.gladtbam.koi.player.engine

import java.io.File

/** 调试版模拟慢设备用的文件：里面写一个毫秒数，最多每秒读一次。文件不存在或写的不是数字时为 0。 */
internal class DebugLoadFile(private val file: File) {
    @Volatile
    private var nextCheckNs = 0L

    @Volatile
    private var value = 0

    fun extraMs(): Int {
        val nowNs = System.nanoTime()
        if (nowNs >= nextCheckNs) {
            nextCheckNs = nowNs + CHECK_INTERVAL_NS
            value = if (file.exists()) file.readText().trim().toIntOrNull()?.coerceAtLeast(0) ?: 0 else 0
        }
        return value
    }

    private companion object {
        const val CHECK_INTERVAL_NS = 1_000_000_000L
    }
}
