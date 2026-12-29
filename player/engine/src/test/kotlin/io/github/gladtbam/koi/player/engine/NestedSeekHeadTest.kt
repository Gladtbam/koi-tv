package io.github.gladtbam.koi.player.engine

import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.ParserException
import androidx.media3.extractor.DefaultExtractorInput
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.PositionHolder
import io.github.gladtbam.koi.core.testing.unused
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class NestedSeekHeadTest {

    private fun bytes(value: Long, size: Int) = ByteArray(size) { (value shr (8 * (size - 1 - it))).toByte() }

    /** 一个 EBML 元素，长度用 [sizeBytes] 个字节写。 */
    private fun element(id: Int, content: ByteArray, sizeBytes: Int = 1): ByteArray {
        val idBytes = bytes(id.toLong(), (32 - Integer.numberOfLeadingZeros(id) + 7) / 8)
        return idBytes + bytes(content.size.toLong() or (1L shl (7 * sizeBytes)), sizeBytes) + content
    }

    private fun entry(id: Int, position: Long) = element(
        MatroskaIds.SEEK,
        element(MatroskaIds.SEEK_ID, bytes(id.toLong(), 4)) + element(MatroskaIds.SEEK_POSITION, bytes(position, 4)),
    )

    private fun seekHead(vararg entries: ByteArray, sizeBytes: Int = 1) =
        element(MatroskaIds.SEEK_HEAD, entries.fold(ByteArray(0)) { all, one -> all + one }, sizeBytes)

    /** 从 [position] 打开 [file]，读到 [failAt] 时网络出错。 */
    private fun open(file: ByteArray, position: Long, failAt: Int = Int.MAX_VALUE): ExtractorInput {
        var next = position.toInt()
        val reader = DataReader { buffer, offset, length ->
            if (next >= failAt) throw IOException("断线")
            if (next >= file.size) return@DataReader C.RESULT_END_OF_INPUT
            val count = minOf(length, file.size - next, 7)
            file.copyInto(buffer, offset, next, next + count)
            next += count
            count
        }
        return DefaultExtractorInput(reader, position, file.size.toLong())
    }

    private fun read(file: ByteArray) = NestedSeekHead.readCuesPosition(open(file, 0))

    @Test
    fun `读出第二个 SeekHead 里的 Cues`() {
        // 不死不幸第 1 集末尾的 SeekHead：Info、Cues、Tags、Chapters
        val real =
            seekHead(
                entry(0x1549A966, 4099),
                entry(MatroskaIds.CUES, 931_566_595),
                entry(0x1254C367, 931_609_356),
                entry(0x1043A770, 69),
            )
        assertEquals(931_566_595L, read(real))
        // 长度用 8 个字节写，前后有 CRC 和 Void
        val padded =
            seekHead(
                element(0xBF, ByteArray(4)),
                entry(MatroskaIds.CUES, 77),
                element(0xEC, ByteArray(9)),
                sizeBytes = 8,
            )
        assertEquals(77L, read(padded + ByteArray(50)))
    }

    @Test
    fun `没列 Cues 或者读不懂时返回 null`() {
        assertNull(read(seekHead(entry(0x1549A966, 4099))))
        assertNull(read(element(MatroskaIds.CUES, ByteArray(40))))
        assertNull(read(ByteArray(64)))
        assertNull(read(ByteArray(64) { 0xFF.toByte() }))
        assertNull(read(ByteArray(3)))
        val whole = seekHead(entry(MatroskaIds.CUES, 77), entry(0x1254C367, 5))
        for (length in 0 until whole.size) assertNull("只有前 $length 字节", read(whole.copyOf(length)))
    }

    private fun NestedSeekHead.list(vararg entries: Pair<Int, Long>, fileLength: Long = 10_000): Boolean {
        for ((id, position) in entries) {
            startEntry()
            entryId(id)
            entryPosition(position)
            endEntry()
        }
        return endSeekHead(fileLength)
    }

    @Test
    fun `只有没列 Cues、又指了文件里另一个 SeekHead 时才跟过去`() {
        fun head() = NestedSeekHead().apply { startSegment(52) }
        val tracks = 0x1654AE6B
        head().let {
            assertTrue(it.list(MatroskaIds.SEEK_HEAD to 9_000L, tracks to 272L))
            assertEquals(9_052L, it.position)
        }
        assertFalse(head().list(MatroskaIds.SEEK_HEAD to 9_000L, MatroskaIds.CUES to 8_000L))
        assertFalse(head().list(MatroskaIds.CUES to 8_000L, MatroskaIds.SEEK_HEAD to 9_000L))
        assertFalse(head().list(tracks to 272L))
        // 文件没下载完整，或者不知道多长
        assertFalse(head().list(MatroskaIds.SEEK_HEAD to 9_948L))
        assertFalse(head().list(MatroskaIds.SEEK_HEAD to 9_000L, fileLength = C.LENGTH_UNSET.toLong()))
        // 两个都在开头：第二个读到 Cues 后就不用跟了
        head().let {
            assertTrue(it.list(MatroskaIds.SEEK_HEAD to 100L))
            assertFalse(it.list(MatroskaIds.CUES to 8_000L))
            assertEquals(C.INDEX_UNSET.toLong(), it.position)
        }
    }

    /** 照 Media3 的样子：读到位置 20 时要求跳到 [target]，之后每次读一个字节。 */
    private class FakeExtractor(private val target: Long) : Extractor {
        val reads = mutableListOf<Long>()
        val seeks = mutableListOf<Long>()
        private var asked = false

        override fun sniff(input: ExtractorInput) = true
        override fun init(output: ExtractorOutput) = Unit
        override fun release() = Unit
        override fun seek(position: Long, timeUs: Long) {
            seeks += position
        }

        override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int {
            reads += input.position
            if (input.position == 20L && !asked) {
                asked = true
                seekPosition.position = target
                return Extractor.RESULT_SEEK
            }
            input.skipFully(1)
            return Extractor.RESULT_CONTINUE
        }
    }

    private val nested = NestedSeekHead().apply {
        startSegment(10)
        assertTrue(list(MatroskaIds.SEEK_HEAD to 190L, fileLength = 1_000))
    }

    /** 200 字节，后面接着 [tail]，补到 1000 字节。 */
    private fun file(tail: ByteArray) = (ByteArray(200) + tail).copyOf(1_000)

    @Test
    fun `先读第二个 SeekHead，再让 Media3 从真正的 Cues 读`() {
        val inner = FakeExtractor(target = 200)
        var notFound = 0
        val extractor = NestedSeekHeadExtractor(inner, nested) { notFound++ }
        val file = file(seekHead(entry(MatroskaIds.CUES, 500)))
        val holder = PositionHolder()

        assertEquals(Extractor.RESULT_SEEK, extractor.read(open(file, 20), holder))
        assertEquals(200L, holder.position)
        assertEquals(Extractor.RESULT_SEEK, extractor.read(open(file, 200), holder))
        assertEquals(510L, holder.position)
        assertEquals(Extractor.RESULT_CONTINUE, extractor.read(open(file, 510), holder))
        // 第二个 SeekHead 没有交给 Media3
        assertEquals(listOf(20L, 510L), inner.reads)
        assertEquals(0, notFound)
    }

    @Test
    fun `找不到 Cues 时回到原来的位置接着播`() {
        for (tail in listOf(
            seekHead(entry(0x1549A966, 5)),
            seekHead(entry(MatroskaIds.CUES, 5_000)),
            seekHead(entry(MatroskaIds.CUES, 190)),
            ByteArray(0),
        )) {
            var notFound = 0
            val extractor = NestedSeekHeadExtractor(FakeExtractor(target = 200), nested) { notFound++ }
            val holder = PositionHolder()
            extractor.read(open(file(tail), 20), holder)
            assertEquals(Extractor.RESULT_SEEK, extractor.read(open(file(tail), 200), holder))
            assertEquals(20L, holder.position)
            assertEquals(1, notFound)
            assertEquals(Extractor.RESULT_CONTINUE, extractor.read(open(file(tail), 20), holder))
        }
    }

    @Test
    fun `读第二个 SeekHead 时断线，重连后再读一次`() {
        val inner = FakeExtractor(target = 200)
        val extractor = NestedSeekHeadExtractor(inner, nested) {}
        val file = file(seekHead(entry(MatroskaIds.CUES, 500)))
        val holder = PositionHolder()
        extractor.read(open(file, 20), holder)
        val broken = open(file, 200, failAt = 210)
        assertThrows(IOException::class.java) { extractor.read(broken, holder) }
        assertEquals(200L, broken.position)
        assertEquals(Extractor.RESULT_SEEK, extractor.read(open(file, 200), holder))
        assertEquals(510L, holder.position)
    }

    @Test
    fun `别的跳转原样交给 Media3`() {
        val inner = FakeExtractor(target = 300)
        val extractor = NestedSeekHeadExtractor(inner, nested) {}
        val file = file(seekHead(entry(MatroskaIds.CUES, 500)))
        val holder = PositionHolder()
        assertEquals(Extractor.RESULT_SEEK, extractor.read(open(file, 20), holder))
        assertEquals(300L, holder.position)
        extractor.read(open(file, 300), holder)
        // 播放时正好从第二个 SeekHead 的位置接着读，也不拦
        extractor.seek(200, 0)
        assertEquals(Extractor.RESULT_CONTINUE, extractor.read(open(file, 200), holder))
        assertEquals(listOf(20L, 300L, 200L), inner.reads)
        assertEquals(listOf(200L), inner.seeks)
    }

    /** 每次读都要跳到 [target]。 */
    private class JumpingExtractor(private val target: Long) : Extractor by unused() {
        override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int {
            seekPosition.position = target
            return Extractor.RESULT_SEEK
        }

        override fun seek(position: Long, timeUs: Long) = Unit
    }

    @Test
    fun `索引的位置写坏了、来回跳个没完时当作没有索引，还在跳就报错`() {
        var notFound = 0
        val extractor = NestedSeekHeadExtractor(JumpingExtractor(target = 300), nested) { notFound++ }
        val file = file(seekHead(entry(MatroskaIds.CUES, 500)))
        val holder = PositionHolder()
        fun read(): Long = extractor.read(open(file, 20), holder).let { holder.position }

        repeat(7) { assertEquals(300L, read()) }
        assertEquals(0, notFound)
        // 从现在的位置接着读
        assertEquals(20L, read())
        assertEquals(1, notFound)
        assertThrows(ParserException::class.java) { repeat(20) { read() } }
        // 用户跳转以后重新数
        extractor.seek(0, 0)
        assertEquals(300L, read())
        assertEquals(1, notFound)
    }
}
