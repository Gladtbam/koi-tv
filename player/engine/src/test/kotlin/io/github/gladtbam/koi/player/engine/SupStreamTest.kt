package io.github.gladtbam.koi.player.engine

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SupStreamTest {

    private fun header(ptsTicks: Long, type: Int, size: Int): ByteArray = byteArrayOf(
        'P'.code.toByte(), 'G'.code.toByte(),
        (ptsTicks shr 24).toByte(), (ptsTicks shr 16).toByte(), (ptsTicks shr 8).toByte(), ptsTicks.toByte(),
        0, 0, 0, 0,
        type.toByte(), (size shr 8).toByte(), size.toByte(),
    )

    private fun segment(ptsTicks: Long, type: Int, payload: ByteArray) =
        checkNotNull(SupFormat.parseHeader(header(ptsTicks, type, payload.size))) to payload

    @Test
    fun `段头按 90 kHz 换成微秒，读出类型和长度`() {
        // 0xF0000000 超过 Int 的范围，确认按无符号数读
        val parsed = checkNotNull(SupFormat.parseHeader(header(0xF000_0000L, 0x15, 0x1234)))

        assertEquals(0xF000_0000L * 100 / 9, parsed.timeUs)
        assertEquals(0x15, parsed.type)
        assertEquals(0x1234, parsed.size)
        assertEquals(1_000_000L, SupFormat.parseHeader(header(90_000, 0x16, 0))!!.timeUs)
    }

    @Test
    fun `开头不是 PG 时不是段头`() {
        val bytes = header(0, 0x16, 0).also { it[0] = 'X'.code.toByte() }

        assertNull(SupFormat.parseHeader(bytes))
        assertNull(SupFormat.parseHeader(ByteArray(5)))
    }

    @Test
    fun `只有 PG 加 PCS 开头才认作 sup`() {
        assertTrue(SupFormat.looksLikeSup(header(0, SupFormat.SEGMENT_PCS, 19)))
        assertFalse(SupFormat.looksLikeSup(header(0, 0x15, 19)))
        assertFalse(SupFormat.looksLikeSup("[Script Info]\nTitle".toByteArray()))
        assertFalse(SupFormat.looksLikeSup("PG".toByteArray()))
    }

    @Test
    fun `一组画面从 PCS 到 END，去掉段头里的 PG 和时间戳`() {
        val assembler = SupDisplaySetAssembler()
        val (pcs, pcsPayload) = segment(90_000, SupFormat.SEGMENT_PCS, byteArrayOf(1, 2))
        val (ods, odsPayload) = segment(90_000, 0x15, byteArrayOf(3))
        val (end, endPayload) = segment(90_000, SupFormat.SEGMENT_END, byteArrayOf())

        assertNull(assembler.add(pcs, 100, pcsPayload))
        assertNull(assembler.add(ods, 115, odsPayload))
        val set = checkNotNull(assembler.add(end, 129, endPayload))

        assertEquals(1_000_000L, set.timeUs)
        assertEquals(100L, set.position)
        assertArrayEquals(byteArrayOf(0x16, 0, 2, 1, 2, 0x15, 0, 1, 3, 0x80.toByte(), 0, 0), set.data)
    }

    @Test
    fun `第一个 PCS 之前的段丢掉，缺 END 时遇到下一个 PCS 也交出前一组`() {
        val assembler = SupDisplaySetAssembler()
        val (ods, odsPayload) = segment(0, 0x15, byteArrayOf(9))
        val (first, firstPayload) = segment(90_000, SupFormat.SEGMENT_PCS, byteArrayOf(1))
        val (second, secondPayload) = segment(180_000, SupFormat.SEGMENT_PCS, byteArrayOf(2))

        assertNull(assembler.add(ods, 0, odsPayload))
        assertNull(assembler.add(first, 14, firstPayload))
        val set = checkNotNull(assembler.add(second, 28, secondPayload))

        assertEquals(1_000_000L, set.timeUs)
        assertEquals(14L, set.position)
        assertArrayEquals(byteArrayOf(0x16, 0, 1, 1), set.data)
    }

    @Test
    fun `一组太大时整组不要，下一组照常`() {
        val assembler = SupDisplaySetAssembler(maxSetBytes = 8)
        val (pcs, pcsPayload) = segment(0, SupFormat.SEGMENT_PCS, byteArrayOf(1))
        val (ods, odsPayload) = segment(0, 0x15, ByteArray(10))
        val (end, endPayload) = segment(0, SupFormat.SEGMENT_END, byteArrayOf())

        assembler.add(pcs, 0, pcsPayload)
        assembler.add(ods, 14, odsPayload)
        assertNull(assembler.add(end, 37, endPayload))

        assembler.add(pcs, 50, pcsPayload)
        assertEquals(50L, assembler.add(end, 64, endPayload)?.position)
    }

    @Test
    fun `跳转后丢掉拼了一半的那组`() {
        val assembler = SupDisplaySetAssembler()
        val (pcs, pcsPayload) = segment(0, SupFormat.SEGMENT_PCS, byteArrayOf(1))
        val (end, endPayload) = segment(0, SupFormat.SEGMENT_END, byteArrayOf())

        assembler.add(pcs, 0, pcsPayload)
        assembler.reset()

        assertNull(assembler.add(end, 14, endPayload))
    }

    @Test
    fun `跳转从不晚于目标时间开始的最后一组读起`() {
        val index = SupSeekIndex()
        assertEquals(0L to 0L, index.seekPoint(5_000_000))

        index.add(1_000_000, 100)
        index.add(2_000_000, 200)
        index.add(3_000_000, 300)

        assertEquals(2_000_000L to 200L, index.seekPoint(2_500_000))
        assertEquals(2_000_000L to 200L, index.seekPoint(2_000_000))
        assertEquals(0L to 0L, index.seekPoint(500_000))
        // 还没读到的地方从读到的最后一组接着读
        assertEquals(3_000_000L to 300L, index.seekPoint(60_000_000))
    }

    @Test
    fun `跳回去重新读到记过的位置时不重复记`() {
        val index = SupSeekIndex()
        index.add(1_000_000, 100)
        index.add(2_000_000, 200)

        index.add(1_000_000, 100)
        index.add(3_000_000, 300)

        assertEquals(1_000_000L to 100L, index.seekPoint(1_500_000))
        assertEquals(3_000_000L to 300L, index.seekPoint(3_000_000))
    }

    @Test
    fun `只有自带全部图片的一组才能当跳转的起点`() {
        fun composition(state: Int) = byteArrayOf(7, 0x80.toByte(), 4, 0x38, 0x10, 0, 1, state.toByte(), 0, 0, 0)
        assertTrue(SupFormat.startsAfresh(composition(0x80)))
        assertTrue(SupFormat.startsAfresh(composition(0x40)))
        assertFalse(SupFormat.startsAfresh(composition(0)))
        assertFalse(SupFormat.startsAfresh(byteArrayOf(7)))
    }
}
