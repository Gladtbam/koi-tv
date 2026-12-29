package io.github.gladtbam.koi.player.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PgsImagesTest {

    private fun section(type: Int, vararg body: Int) =
        byteArrayOf(type.toByte(), (body.size shr 8).toByte(), body.size.toByte()) +
            body.map { it.toByte() }.toByteArray()

    private fun image(width: Int, height: Int, flags: Int = 0xC0) =
        section(0x15, 0, 1, 0, flags, 0, 0, 40, width shr 8, width, height shr 8, height, 1, 2, 3)

    private val screen = section(0x16, 7, 0x80, 4, 0x38, 0x10)

    private fun fit(data: ByteArray) = PgsImages.fit(data, 0, data.size)

    @Test
    fun `正常大小的图放行`() {
        assertTrue(fit(screen + image(1920, 1080) + image(600, 80)))
        assertTrue(fit(ByteArray(0)))
        assertTrue(PgsImages.fit(byteArrayOf(9, 9) + image(1920, 1080), 2, 17))
    }

    @Test
    fun `有一张大得离谱时整组跳过`() {
        assertFalse(fit(screen + image(600, 80) + image(65535, 65535)))
        assertFalse(fit(image(65535, 200)))
        assertFalse(PgsImages.fit(byteArrayOf(9, 9) + image(60000, 60000), 2, 17))
    }

    @Test
    fun `接在后面的图片段没有宽高，不看`() {
        assertTrue(fit(image(65535, 65535, flags = 0x40)))
    }

    @Test
    fun `数据不完整时不读到外面去`() {
        val whole = screen + image(65535, 65535)
        for (length in 0 until whole.size) assertTrue("只有前 $length 字节", PgsImages.fit(whole, 0, length))
        assertTrue(fit(section(0x15, 0, 1, 0, 0x80, 0, 0)))
    }
}
