package io.github.gladtbam.koi.core.ui

import kotlin.math.abs

/**
 * 把短文字编成二维码，局域网页面的地址用。只做用得到的部分：字节模式、纠错等级 M、版本 1–3（最多 [MAX_BYTES] 字节，
 * 局域网地址最长 28 字节），这几个版本只有一个纠错块。按 ISO/IEC 18004 实现。
 */
class QrCode private constructor(val size: Int, private val dark: BooleanArray) {

    /** 第 [y] 行第 [x] 列是不是黑的，不含四周的留白。 */
    fun isDark(x: Int, y: Int): Boolean = dark[y * size + x]

    /** [dataBytes]、[eccBytes] 是数据和纠错码的字节数，[alignment] 是右下角定位小方块的中心，版本 1 没有。 */
    private enum class Version(val dataBytes: Int, val eccBytes: Int, val alignment: Int?) {
        V1(16, 10, null),
        V2(28, 16, 18),
        V3(44, 26, 22),
        ;

        val size: Int get() = 21 + ordinal * 4

        /** 开头的模式和长度占 12 位，按两个字节算。 */
        val capacity: Int get() = dataBytes - 2
    }

    companion object {
        /** 能编的最长文字，按 UTF-8 算。 */
        const val MAX_BYTES = 42

        /** 二维码四周要留的空白，单位是一个小格。 */
        const val QUIET_ZONE = 4

        /** 文字太长时返回 null。 */
        fun encode(text: String): QrCode? {
            val bytes = text.toByteArray(Charsets.UTF_8)
            val version = Version.entries.firstOrNull { bytes.size <= it.capacity } ?: return null
            val data = dataCodewords(bytes, version)
            val codewords = data + reedSolomon(data, version.eccBytes)
            // 八种掩码里用扣分最少的，避免大片同色和像定位图案的条纹
            val best = (0..7).map { Grid(version).apply { draw(codewords, mask = it) } }.minBy { it.penalty() }
            return QrCode(version.size, best.dark)
        }

        private fun dataCodewords(bytes: ByteArray, version: Version): IntArray {
            val bits = ArrayList<Boolean>(version.dataBytes * 8)
            fun add(value: Int, count: Int) {
                for (i in count - 1 downTo 0) bits += value shr i and 1 == 1
            }
            add(0b0100, 4) // 字节模式
            add(bytes.size, 8)
            bytes.forEach { add(it.toInt() and 0xFF, 8) }
            // 结束符正好补满半个字节
            add(0, 4)
            val padding = intArrayOf(0xEC, 0x11)
            var next = 0
            while (bits.size < version.dataBytes * 8) add(padding[next++ % 2], 8)
            return IntArray(version.dataBytes) { byte ->
                (0 until 8).fold(0) { value, bit -> value shl 1 or if (bits[byte * 8 + bit]) 1 else 0 }
            }
        }

        /** GF(2^8) 上的乘法，模多项式 0x11D。 */
        private fun multiply(a: Int, b: Int): Int {
            var product = 0
            for (i in 7 downTo 0) {
                product = product shl 1 xor (product ushr 7) * 0x11D
                product = product xor (b ushr i and 1) * a
            }
            return product
        }

        private fun reedSolomon(data: IntArray, count: Int): IntArray {
            // 生成多项式 (x - 2^0)(x - 2^1)…，最高次的系数 1 不存
            val generator = IntArray(count).also { it[count - 1] = 1 }
            var root = 1
            repeat(count) {
                for (i in 0 until count) {
                    generator[i] = multiply(generator[i], root)
                    if (i + 1 < count) generator[i] = generator[i] xor generator[i + 1]
                }
                root = multiply(root, 2)
            }
            val remainder = IntArray(count)
            data.forEach { byte ->
                val factor = byte xor remainder[0]
                remainder.copyInto(remainder, 0, 1)
                remainder[count - 1] = 0
                for (i in 0 until count) remainder[i] = remainder[i] xor multiply(generator[i], factor)
            }
            return remainder
        }
    }

    private class Grid(private val version: Version) {
        private val size = version.size
        val dark = BooleanArray(size * size)

        /** 定位图案、时序线和格式信息占的格子，不放数据，也不加掩码。 */
        private val reserved = BooleanArray(size * size)

        private fun set(x: Int, y: Int, value: Boolean) {
            dark[y * size + x] = value
            reserved[y * size + x] = true
        }

        fun draw(codewords: IntArray, mask: Int) {
            for (i in 0 until size) {
                set(6, i, i % 2 == 0)
                set(i, 6, i % 2 == 0)
            }
            finder(3, 3)
            finder(size - 4, 3)
            finder(3, size - 4)
            version.alignment?.let { center ->
                for (dy in -2..2) for (dx in -2..2) set(center + dx, center + dy, maxOf(abs(dx), abs(dy)) != 1)
            }
            format(mask)
            data(codewords)
            for (y in 0 until size) {
                for (x in 0 until size) {
                    val i = y * size + x
                    if (!reserved[i] && masked(mask, x, y)) dark[i] = !dark[i]
                }
            }
        }

        /** 角上的定位图案，连同外面一圈空白。 */
        private fun finder(centerX: Int, centerY: Int) {
            for (dy in -4..4) {
                for (dx in -4..4) {
                    val x = centerX + dx
                    val y = centerY + dy
                    val ring = maxOf(abs(dx), abs(dy))
                    if (x in 0 until size && y in 0 until size) set(x, y, ring != 2 && ring != 4)
                }
            }
        }

        /** 纠错等级（M 是 00）和掩码编号，加上纠错码写两份。 */
        private fun format(mask: Int) {
            var remainder = mask
            repeat(10) { remainder = remainder shl 1 xor (remainder ushr 9) * 0x537 }
            val bits = (mask shl 10 or remainder) xor 0x5412
            fun bit(i: Int) = bits shr i and 1 == 1
            for (i in 0..5) set(8, i, bit(i))
            set(8, 7, bit(6))
            set(8, 8, bit(7))
            set(7, 8, bit(8))
            for (i in 9..14) set(14 - i, 8, bit(i))
            for (i in 0..7) set(size - 1 - i, 8, bit(i))
            for (i in 8..14) set(8, size - 15 + i, bit(i))
            // 固定是黑的一格
            set(8, size - 8, true)
        }

        /** 从右下角开始，每次两列，上下来回地放。 */
        private fun data(codewords: IntArray) {
            var bit = 0
            var right = size - 1
            var upward = true
            while (right >= 1) {
                // 第 6 列是时序线，跳过去
                if (right == 6) right--
                for (step in 0 until size) {
                    val y = if (upward) size - 1 - step else step
                    for (x in intArrayOf(right, right - 1)) {
                        val i = y * size + x
                        if (reserved[i]) continue
                        // 剩下的几格放 0
                        dark[i] = bit < codewords.size * 8 && codewords[bit ushr 3] shr (7 - (bit and 7)) and 1 == 1
                        bit++
                    }
                }
                upward = !upward
                right -= 2
            }
        }

        private fun masked(mask: Int, x: Int, y: Int): Boolean = when (mask) {
            0 -> (x + y) % 2 == 0
            1 -> y % 2 == 0
            2 -> x % 3 == 0
            3 -> (x + y) % 3 == 0
            4 -> (x / 3 + y / 2) % 2 == 0
            5 -> x * y % 2 + x * y % 3 == 0
            6 -> (x * y % 2 + x * y % 3) % 2 == 0
            else -> ((x + y) % 2 + x * y % 3) % 2 == 0
        }

        fun penalty(): Int {
            val rows = List(size) { y -> BooleanArray(size) { x -> dark[y * size + x] } }
            val columns = List(size) { x -> BooleanArray(size) { y -> dark[y * size + x] } }
            var score = (rows + columns).sumOf { linePenalty(it) }
            for (y in 0 until size - 1) {
                for (x in 0 until size - 1) {
                    if (rows[y][x] == rows[y][x + 1] && rows[y][x] == rows[y + 1][x] &&
                        rows[y][x] == rows[y + 1][x + 1]
                    ) {
                        score += 3
                    }
                }
            }
            // 黑格的比例离一半每差 5% 扣 10 分
            val percent = dark.count { it } * 100 / dark.size
            return score + abs(percent - 50) / 5 * 10
        }

        private fun linePenalty(line: BooleanArray): Int {
            var score = 0
            var run = 1
            for (i in 1..size) {
                if (i < size && line[i] == line[i - 1]) {
                    run++
                } else {
                    if (run >= 5) score += run - 2
                    run = 1
                }
            }
            for (i in 0..size - FINDER_LIKE.size) {
                if (FINDER_LIKE.indices.all { line[i + it] == FINDER_LIKE[it] }) score += 40
                if (FINDER_LIKE.indices.all { line[i + it] == FINDER_LIKE[FINDER_LIKE.lastIndex - it] }) score += 40
            }
            return score
        }

        private companion object {
            /** 黑白 1:1:3:1:1 再加四格白，和定位图案像，会干扰识别。 */
            val FINDER_LIKE = "10111010000".map { it == '1' }
        }
    }
}
