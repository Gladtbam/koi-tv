package io.github.gladtbam.koi.core.designsystem.image

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BlurHashTest {

    private val chars = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz#$%*+,-.:;=?@[]^_{|}~"

    private fun encode83(value: Int, length: Int): String =
        (length - 1 downTo 0).joinToString("") { power ->
            var divisor = 1
            repeat(power) { divisor *= 83 }
            chars[value / divisor % 83].toString()
        }

    /** 只有平均色、没有细节分量的 BlurHash，解码后应该是一整片纯色。 */
    private fun solidColor(rgb: Int) = "00" + encode83(rgb, 4)

    @Test
    fun `纯色的 BlurHash 解码成一整片同样的颜色`() {
        val pixels = BlurHash.decode(solidColor(0x336699), 4, 3)!!
        assertArrayEquals(IntArray(12) { 0xFF336699.toInt() }, pixels)
    }

    @Test
    fun `官方示例能解码出指定尺寸的不透明像素`() {
        val pixels = BlurHash.decode("LEHV6nWB2yk8pyo0adR*.7kCMdnj", 32, 20)
        assertNotNull(pixels)
        assertEquals(32 * 20, pixels!!.size)
        assertTrue(pixels.all { it ushr 24 == 0xFF })
        // 有细节分量，不应该是一整片同色
        assertTrue(pixels.toSet().size > 1)
    }

    @Test
    fun `格式不对时返回空`() {
        assertNull(BlurHash.decode("", 4, 4))
        assertNull(BlurHash.decode("LEHV6n", 4, 4)) // 长度和分量数对不上
        assertNull(BlurHash.decode("00中文字符", 4, 4)) // 不是 base83 字符
    }
}
