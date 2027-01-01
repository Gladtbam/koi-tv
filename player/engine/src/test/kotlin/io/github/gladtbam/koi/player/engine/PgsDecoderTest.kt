package io.github.gladtbam.koi.player.engine

import kotlin.random.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PgsDecoderTest {

    private val decoder = PgsDecoder()

    private fun section(type: Int, vararg body: Int) =
        byteArrayOf(type.toByte(), (body.size shr 8).toByte(), body.size.toByte()) +
            body.map { it.toByte() }.toByteArray()

    private fun u16(value: Int) = intArrayOf(value shr 8, value and 0xFF)

    /** 一张图片放在哪：编号、左、上，[crop] 是左、上、宽、高。 */
    private fun at(picture: Int, x: Int, y: Int, crop: IntArray? = null): IntArray =
        u16(picture) + intArrayOf(0, if (crop == null) 0 else 0x80) + u16(x) + u16(y) +
            (crop?.flatMap { u16(it).toList() }?.toIntArray() ?: intArrayOf())

    private fun composition(state: Int, vararg objects: IntArray, palette: Int = 0, height: Int = 1080) = section(
        0x16,
        *u16(1920), *u16(height), 0x10, 0, 1, state, 0, palette, objects.size,
        *objects.fold(intArrayOf()) { all, one -> all + one },
    )

    private fun palette(vararg entries: IntArray, id: Int = 0) =
        section(0x14, id, 0, *entries.fold(intArrayOf()) { all, one -> all + one })

    private fun picture(id: Int, width: Int, height: Int, vararg data: Int, flags: Int = 0xC0, total: Int = data.size) =
        section(0x15, *u16(id), 0, flags, 0, *u16(total + 4), *u16(width), *u16(height), *data)

    private val end = section(0x80)

    /** 1 号白色、2 号黑色，都不透明；0 号没给，是透明的。 */
    private val colors = palette(intArrayOf(1, 235, 128, 128, 255), intArrayOf(2, 16, 128, 128, 255))

    private val dot = intArrayOf(1, 0, 0)
    private val white = 0xFFFFFFFF.toInt()
    private val black = 0xFF000000.toInt()

    private fun decode(data: ByteArray, render: Boolean = true) = decoder.decode(data, 0, data.size, render)

    @Test
    fun `同时有两处字幕时两张都画，各在各的位置`() {
        val images = decode(
            composition(0x80, at(0, 700, 950), at(1, 120, 90)) + colors +
                picture(0, 2, 1, 1, 2, 0, 0) + picture(1, 1, 1, *dot) + end,
        )

        assertEquals(listOf(700 to 950, 120 to 90), images.map { it.x to it.y })
        assertEquals(listOf(2 to 1, 1 to 1), images.map { it.width to it.height })
        assertArrayEquals(intArrayOf(white, black), images[0].pixels)
        assertEquals(1920 to 1080, images[0].planeWidth to images[0].planeHeight)
    }

    @Test
    fun `只换调色板的几组接着用前面的图片，淡出时不会提前消失`() {
        decode(composition(0x80, at(0, 10, 20)) + colors + picture(0, 1, 1, *dot) + end)
        val faded = decode(composition(0, at(0, 10, 20)) + palette(intArrayOf(1, 235, 128, 128, 100)) + end)

        assertEquals(0x64FFFFFF, faded.single().pixels.single())
        // 换另一个编号的调色板也行；位置以这一组写的为准
        val other = decode(
            composition(0, at(0, 30, 40), palette = 1) + palette(intArrayOf(1, 16, 128, 128, 255), id = 1) + end,
        )
        assertEquals(black, other.single().pixels.single())
        assertEquals(30 to 40, other.single().x to other.single().y)
    }

    @Test
    fun `新的一段开始后，前面的图片不再用`() {
        decode(composition(0x80, at(0, 10, 20)) + colors + picture(0, 1, 1, *dot) + end)
        assertTrue(decode(composition(0x80, at(0, 10, 20)) + colors + end).isEmpty())

        decode(composition(0x40, at(0, 10, 20)) + colors + picture(0, 1, 1, *dot) + end)
        decoder.reset()
        assertTrue(decode(composition(0, at(0, 10, 20)) + colors + end).isEmpty())
    }

    @Test
    fun `从一段的中间读起时，差的从单独读来的那几组里补上`() {
        val first = composition(0x80, at(0, 10, 20)) + colors + picture(0, 1, 1, *dot) + end
        val earlier = PgsDecoder().apply { decode(first, 0, first.size) }
        // 先读到了只换了一点颜色的一组，画不出来；补上以后，换过的颜色以后来的为准
        assertTrue(decode(composition(0, at(0, 10, 20)) + palette(intArrayOf(1, 16, 128, 128, 255)) + end).isEmpty())
        decoder.fillFrom(earlier)
        assertEquals(black, decode(composition(0, at(0, 10, 20)) + end).single().pixels.single())

        // 已经读到新的一段了，晚到的不算
        assertTrue(decode(composition(0x80) + end).isEmpty())
        decoder.fillFrom(earlier)
        assertTrue(decode(composition(0, at(0, 10, 20)) + end).isEmpty())
        // 跳转以后重新来过
        decoder.reset()
        decoder.fillFrom(earlier)
        assertEquals(white, decode(composition(0, at(0, 10, 20)) + end).single().pixels.single())
    }

    @Test
    fun `一组组补上时，以前面几组里最后给的为准`() {
        val sets = listOf(
            composition(0x80, at(0, 10, 20)) +
                palette(intArrayOf(1, 235, 128, 128, 16), intArrayOf(2, 16, 128, 128, 255)) +
                picture(0, 1, 1, *dot) + end,
            composition(0, at(0, 10, 20)) + palette(intArrayOf(1, 235, 128, 128, 255)) + end,
            composition(0, at(0, 10, 20)) + picture(0, 2, 1, 1, 2, 0, 0) + end,
        )
        // 自己读到的把 2 号颜色改成了透明的，不算没给
        val moved = composition(0, at(0, 30, 40)) + palette(intArrayOf(2, 16, 128, 128, 0)) + end
        assertTrue(decode(moved).isEmpty())
        val earlier = PgsDecoder()
        for (set in sets) {
            earlier.decode(set, 0, set.size)
            decoder.fillFrom(earlier)
        }
        assertArrayEquals(intArrayOf(white, 0), decode(moved).single().pixels.also { it[1] = it[1] and black })
    }

    @Test
    fun `看开头就知道要不要接着前面几组`() {
        fun continues(data: ByteArray, shown: Boolean = true) =
            PgsDecoder.continuesEarlier(data.copyOf(PgsDecoder.START_BYTES), shown)
        assertTrue(continues(composition(0, at(0, 1, 1)) + end))
        assertFalse(continues(composition(0x80, at(0, 1, 1)) + end))
        assertFalse(continues(composition(0x40, at(0, 1, 1)) + end))
        assertFalse("清屏不用图片", continues(composition(0) + end))
        assertTrue("路过的清屏不是一段的开头", continues(composition(0) + end, shown = false))
        assertFalse(continues(composition(0x80) + end, shown = false))
        assertFalse("文字字幕", continues("1,0,Default,,0,0,0,,你好".toByteArray()))
        assertFalse(continues(ByteArray(0)))
    }

    @Test
    fun `没有图片的一组是清屏`() {
        assertTrue(decode(composition(0x80, at(0, 1, 1)) + colors + picture(0, 1, 1, *dot) + end).isNotEmpty())
        assertTrue(decode(composition(0) + end).isEmpty())
    }

    @Test
    fun `跳过的一组不画，里面的图片后面还能用`() {
        val first = composition(0x80, at(0, 10, 20)) + colors + picture(0, 1, 1, *dot) + end
        assertTrue(decode(first, render = false).isEmpty())
        assertEquals(1, decode(composition(0, at(0, 10, 20)) + end).size)
    }

    @Test
    fun `几种长度的游程都认，一行写多了不会串到下一行`() {
        val image = decode(
            composition(0x80, at(0, 0, 0)) + colors + picture(
                0, 300, 3,
                // 第一行：2 个透明、100 个白（长度两个字节）、3 个黑，其余没写
                0, 2, 0, 0xC0, 100, 1, 0, 0x83, 2, 0, 0,
                // 第二行：256+40 个透明，再 20 个白，只放得下 4 个
                0, 0x41, 40, 0, 0x94, 1, 0, 0,
                2, 0, 0,
            ) + end,
        ).single()

        fun row(y: Int) = image.pixels.copyOfRange(y * 300, (y + 1) * 300)
        assertArrayEquals(IntArray(2) + IntArray(100) { white } + IntArray(3) { black } + IntArray(195), row(0))
        assertArrayEquals(IntArray(296) + IntArray(4) { white }, row(1))
        assertArrayEquals(intArrayOf(black) + IntArray(299), row(2))
    }

    @Test
    fun `一张图片分几段给，没收全的不画`() {
        val whole = composition(0x80, at(0, 0, 0)) + colors + picture(0, 2, 1, 1, flags = 0x80, total = 4)
        val rest = section(0x15, 0, 0, 0, 0x40, 2, 0, 0)
        assertTrue(decode(whole + end).isEmpty())
        assertArrayEquals(intArrayOf(white, black), decode(whole + rest + end).single().pixels)
    }

    @Test
    fun `只显示裁剪出来的那一块`() {
        val data = picture(0, 3, 2, 1, 2, 1, 0, 0, 2, 1, 2, 0, 0)
        val image = decode(composition(0x80, at(0, 5, 6, intArrayOf(1, 0, 9, 2))) + colors + data + end).single()

        assertEquals(2 to 2, image.width to image.height)
        assertArrayEquals(intArrayOf(black, white, white, black), image.pixels)
    }

    @Test
    fun `高清的颜色按 BT709，标清的按 BT601`() {
        // 75% 红，两种标准的写法
        fun red(height: Int, luma: Int, cr: Int, cb: Int): Int = decode(
            composition(0x80, at(0, 0, 0), height = height) + palette(intArrayOf(1, luma, cr, cb, 255)) +
                picture(0, 1, 1, *dot) + end,
        ).single().pixels.single()

        for (color in listOf(red(1080, 51, 212, 109), red(480, 65, 212, 100))) {
            assertEquals(191f, (color shr 16 and 0xFF).toFloat(), 2f)
            assertEquals(0f, (color shr 8 and 0xFF).toFloat(), 2f)
            assertEquals(0f, (color and 0xFF).toFloat(), 2f)
        }
    }

    @Test
    fun `大得离谱的图片只跳过它自己`() {
        val images = decode(
            composition(0x80, at(0, 1, 1), at(1, 2, 2)) + colors +
                picture(0, 65535, 65535, *dot) + picture(1, 1, 1, *dot) + end,
        )
        assertEquals(listOf(2), images.map { it.x })
    }

    @Test
    fun `写着的长度很大、图片很多时也不占很多内存`() {
        // 每张只有几个字节，却都说自己有 8 MB
        val claims = (0 until 2_000).fold(composition(0x80) + colors) { all, id ->
            all + section(0x15, *u16(id), 0, 0x80, 0x7F, 0, 0, 0, 100, 0, 100, 1)
        }
        assertTrue(decode(claims).isEmpty())
    }

    @Test
    fun `数据不完整或者被改坏时不抛异常`() {
        val whole = composition(0x80, at(0, 5, 6, intArrayOf(1, 0, 2, 2)), at(1, 9, 9)) + colors +
            picture(0, 3, 2, 1, 2, 1, 0, 0, 0, 0x83, 2, 0, 0) + picture(1, 1, 1, *dot) + end
        assertEquals(2, decode(whole).size)
        for (length in 0..whole.size) decoder.decode(whole, 0, length)
        val random = Random(35)
        repeat(20_000) {
            val broken = whole.copyOf()
            repeat(random.nextInt(1, 6)) { broken[random.nextInt(broken.size)] = random.nextInt().toByte() }
            decode(broken)
        }
    }
}
