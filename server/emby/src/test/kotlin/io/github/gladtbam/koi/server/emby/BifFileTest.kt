package io.github.gladtbam.koi.server.emby

import java.io.ByteArrayOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BifFileTest {

    private fun le(value: Long) = byteArrayOf(
        (value and 0xFF).toByte(),
        (value shr 8 and 0xFF).toByte(),
        (value shr 16 and 0xFF).toByte(),
        (value shr 24 and 0xFF).toByte(),
    )

    /** 按 Roku 的格式拼一个 BIF：文件头、索引表（含结束标记）、图片。 */
    private fun bif(images: List<ByteArray>, offsetShift: Int = 0): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0x89.toByte(), 0x42, 0x49, 0x46, 0x0D, 0x0A, 0x1A, 0x0A))
        out.write(le(0))
        out.write(le(images.size.toLong()))
        out.write(le(10_000))
        out.write(ByteArray(44))
        var offset = 64L + (images.size + 1) * 8L + offsetShift
        images.forEachIndexed { index, image ->
            out.write(le(index.toLong()))
            out.write(le(offset))
            offset += image.size
        }
        out.write(le(0xFFFFFFFFL))
        out.write(le(offset))
        images.forEach { out.write(it) }
        return out.toByteArray()
    }

    private val images = listOf(byteArrayOf(1, 2, 3), byteArrayOf(4, 5), byteArrayOf(6, 7, 8, 9))

    @Test
    fun `按序号取出每张图片`() {
        val file = BifFile.parse(bif(images))!!
        assertEquals(3, file.count)
        images.forEachIndexed { index, image -> assertArrayEquals(image, file.image(index)) }
        assertNull(file.image(3))
        assertNull(file.image(-1))
    }

    @Test
    fun `没有图片的 BIF 当作没有缩略图`() {
        // Emby 对没生成缩略图的视频也返回一个文件，只有文件头和结束标记
        assertNull(BifFile.parse(bif(emptyList())))
    }

    @Test
    fun `文件标志不对、数据不完整或位置对不上时解析失败`() {
        val good = bif(images)
        assertNull(BifFile.parse(good.copyOf().also { it[1] = 0 }))
        assertNull(BifFile.parse(good.copyOf(good.size - 1)))
        assertNull(BifFile.parse(good.copyOf(40)))
        // 图片位置指进了索引表
        assertNull(BifFile.parse(bif(images, offsetShift = -8)))
    }
}
