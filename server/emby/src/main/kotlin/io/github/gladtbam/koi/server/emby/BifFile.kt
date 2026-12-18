package io.github.gladtbam.koi.server.emby

/**
 * BIF 文件：Roku 定的拖动预览缩略图格式，Emby 沿用。所有整数都是小端 32 位：
 *
 * - 0–7：文件标志 `89 42 49 46 0D 0A 1A 0A`
 * - 8–11：版本，12–15：图片数 N，16–19：时间单位（毫秒），20–63：保留
 * - 64 起：N 项（时间序号，图片起始位置），再加一项结束标记（`FFFFFFFF`，最后一张图的结束位置）
 * - 之后是一张接一张的 JPEG
 *
 * 图片按时间排好，第 n 项就是第 n 张缩略图。
 */
internal class BifFile private constructor(
    private val data: ByteArray,
    private val offsets: IntArray,
) {
    val count: Int get() = offsets.size - 1

    /** 第 [index] 张缩略图的 JPEG；超出范围时为 null。 */
    fun image(index: Int): ByteArray? =
        if (index in 0 until count) data.copyOfRange(offsets[index], offsets[index + 1]) else null

    companion object {
        private val MAGIC = byteArrayOf(0x89.toByte(), 0x42, 0x49, 0x46, 0x0D, 0x0A, 0x1A, 0x0A)
        private const val HEADER_SIZE = 64
        private const val COUNT_OFFSET = 12
        private const val ENTRY_SIZE = 8

        /** 解析失败（不是 BIF、数据不完整、位置对不上）时为 null。 */
        fun parse(data: ByteArray): BifFile? {
            if (data.size < HEADER_SIZE || MAGIC.indices.any { data[it] != MAGIC[it] }) return null
            val count = readInt(data, COUNT_OFFSET)
            if (count <= 0) return null
            val tableEnd = HEADER_SIZE.toLong() + (count.toLong() + 1) * ENTRY_SIZE
            if (tableEnd > data.size) return null
            val offsets = IntArray(count + 1) { readInt(data, HEADER_SIZE + it * ENTRY_SIZE + 4) }
            // 每张图都在表之后、文件之内，而且一张接一张
            for (i in 0 until count) {
                if (offsets[i] < tableEnd || offsets[i] >= offsets[i + 1]) return null
            }
            if (offsets[count] > data.size) return null
            return BifFile(data, offsets)
        }

        /** 小端 32 位无符号数；超过 Int 范围的当作无效（-1）。 */
        private fun readInt(data: ByteArray, position: Int): Int {
            val value = (data[position].toLong() and 0xFF) or
                ((data[position + 1].toLong() and 0xFF) shl 8) or
                ((data[position + 2].toLong() and 0xFF) shl 16) or
                ((data[position + 3].toLong() and 0xFF) shl 24)
            return if (value > Int.MAX_VALUE) -1 else value.toInt()
        }
    }
}
