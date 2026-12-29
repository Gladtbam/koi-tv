package io.github.gladtbam.koi.core.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QrCodeTest {

    private fun QrCode.text(): String = (0 until size).joinToString("\n") { y ->
        (0 until size).joinToString("") { x -> if (isDark(x, y)) "#" else "." }
    }

    /** 下面的图案用 macOS 的 Vision 识别过，读出来就是这个地址。 */
    @Test
    fun `局域网地址编成能识别的二维码`() {
        val expected = """
            #######.....###...#######
            #.....#..#.#...#..#.....#
            #.###.#.#...#.....#.###.#
            #.###.#.#...##..#.#.###.#
            #.###.#.##..#.#...#.###.#
            #.....#.#..#####..#.....#
            #######.#.#.#.#.#.#######
            ........#.#...#.#........
            #.#####.....##.##.#####..
            #..#.#.#..#####........#.
            #.#.#.#.##.#...###...#.##
            ######.###..#.##........#
            ##..#.##.##.##.##.###.###
            #####...##....#..#...#.#.
            #.#..##.#.###..#..##.#.##
            #...#.....##....#.#..#..#
            #..#.##.##.#....#####.#..
            ........#...##.##...###..
            #######...#..##.#.#.#####
            #.....#.#.#.##.##...##.##
            #.###.#.###.#.###########
            #.###.#.###....##.###.###
            #.###.#.#..##..#......#.#
            #.....#..#.#..#.##.###..#
            #######.#..#...#...######
        """.trimIndent()
        assertEquals(expected, QrCode.encode("http://10.0.2.16:8790")?.text())
    }

    @Test
    fun `按长度选大小，太长时编不了`() {
        assertEquals(21, QrCode.encode("a".repeat(14))?.size)
        assertEquals(25, QrCode.encode("a".repeat(15))?.size)
        assertEquals(25, QrCode.encode("a".repeat(26))?.size)
        // 最长的局域网地址
        assertEquals(29, QrCode.encode("http://192.168.100.200:60123")?.size)
        assertEquals(29, QrCode.encode("a".repeat(QrCode.MAX_BYTES))?.size)
        assertNull(QrCode.encode("a".repeat(QrCode.MAX_BYTES + 1)))
        // 按 UTF-8 的字节数算
        assertNull(QrCode.encode("锦".repeat(15)))
    }
}
