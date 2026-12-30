package io.github.gladtbam.koi.player.engine

import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.SeekPoint
import java.io.ByteArrayOutputStream
import java.io.IOException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EarlierLinesTest {

    /** 一个刻度是一毫秒。 */
    private fun index(vararg lines: SubtitleLine) = SubtitleLineIndex(1_000_000).apply { lines.forEach(::add) }

    private fun line(seconds: Int, lasts: Int?, cluster: Long, track: Int = 3, offset: Long = 0) =
        SubtitleLine(track, seconds * 1_000L, lasts?.let { it * 1_000L }, cluster, offset)

    private fun SubtitleLineIndex.at(seconds: Int, readFrom: Long, from: Int = seconds, track: Int = 3) =
        shownAt(track, from * 1_000_000L, seconds * 1_000_000L, readFrom).map { (it.time / 1_000).toInt() }

    @Test
    fun `只要正在显示、又在开始读的位置之前的`() {
        val index = index(
            line(1, 3, cluster = 100),
            line(8, 5, cluster = 200),
            line(9, 1, cluster = 200),
            line(11, 9, cluster = 300),
            line(20, 5, cluster = 400),
            line(8, 9, cluster = 200, track = 4),
        )
        assertEquals(listOf(8), index.at(12, readFrom = 300))
        // 刚好在这时结束的不算
        assertEquals(emptyList<Int>(), index.at(13, readFrom = 300))
        // 从更前面读起，自己会读到
        assertEquals(emptyList<Int>(), index.at(12, readFrom = 200))
        assertEquals(emptyList<Int>(), index.at(12, readFrom = 300, track = 5))
        // 字幕往后挪了 9 秒，3 秒到 12 秒之间的都可能还在显示
        assertEquals(listOf(9, 8, 1), index.at(12, readFrom = 300, from = 3))
    }

    @Test
    fun `没写显示多久的只看最近的一句，太久以前的不要`() {
        val index = index(line(1, null, cluster = 100), line(5, null, cluster = 100), line(9, null, cluster = 300))
        assertEquals(listOf(5), index.at(8, readFrom = 300))
        assertEquals(listOf(5), index.at(15, readFrom = 300))
        assertEquals(emptyList<Int>(), index.at(16, readFrom = 300))
    }

    @Test
    fun `同时有很多句时只要最晚开始的几句`() {
        val index = index(*Array(100) { line(it, 1_000, cluster = 100) })
        assertEquals(listOf(99, 98, 97, 96), index.at(200, readFrom = 300))
    }

    private fun element(id: Int, content: ByteArray, sizeBytes: Int = 4): ByteArray {
        val out = ByteArrayOutputStream()
        for (shift in 24 downTo 0 step 8) if (id ushr shift != 0) out.write(id ushr shift)
        for (index in sizeBytes - 1 downTo 0) {
            val marker = if (index == sizeBytes - 1) 1 shl 8 - sizeBytes else 0
            out.write(marker or (content.size ushr index * 8 and 0xFF))
        }
        out.write(content)
        return out.toByteArray()
    }

    /** 轨道号、从 Cluster 算起的时间、标志，后面是内容。 */
    private fun block(track: Int, relative: Int, text: String) =
        byteArrayOf((0x80 or track).toByte(), (relative shr 8).toByte(), relative.toByte(), 0) + text.toByteArray()

    private class Bytes(private val file: ByteArray) : PieceReader {
        var reads = 0
        var cancelled = false
        override fun read(position: Long, length: Int): ByteArray {
            reads++
            if (cancelled) throw IOException()
            return file.copyOfRange(position.toInt(), minOf(position.toInt() + length, file.size))
        }

        override fun cancel() {
            cancelled = true
        }
    }

    private val before = ByteArray(37) { 0xA0.toByte() }

    /** 文件里从第 37 字节开始的一个 Cluster：时间，一段画面，然后是 [subtitle]。返回文件和 [subtitle] 的位置。 */
    private fun file(subtitle: ByteArray, sizeBytes: Int = 4): Pair<ByteArray, Long> {
        val first = element(MatroskaIds.CLUSTER_TIME, byteArrayOf(0x27, 0x10)) +
            element(MatroskaIds.SIMPLE_BLOCK, block(1, 0, "画面".repeat(50)))
        val rest = element(MatroskaIds.SIMPLE_BLOCK, block(1, 40, "画面"))
        return before + element(MatroskaIds.CLUSTER, first + subtitle + rest, sizeBytes) to first.size.toLong()
    }

    private fun group(track: Int, text: String) = element(
        MatroskaIds.BLOCK_GROUP,
        element(MatroskaIds.BLOCK, block(track, -200, text)) +
            element(MatroskaIds.BLOCK_DURATION, byteArrayOf(0x07, 0xD0.toByte())),
    )

    @Test
    fun `照着索引找到那一句，Cluster 的开头有长有短`() {
        for (sizeBytes in listOf(4, 8)) {
            val (file, offset) = file(group(3, "你好"), sizeBytes)
            val reader = Bytes(file)
            val found = checkNotNull(LineFinder(reader).find(SubtitleLine(3, 9_800, null, 37, offset)))
            assertEquals(10_000, found.clusterTime)
            assertEquals(2_000L, found.duration)
            assertArrayEquals(block(3, -200, "你好"), found.block)
            assertEquals(1, reader.reads)
        }
    }

    @Test
    fun `没有显示时长的写成 SimpleBlock；一次读不完的再读一次`() {
        val picture = "图".repeat(20_000)
        val (file, offset) = file(element(MatroskaIds.SIMPLE_BLOCK, block(3, 500, picture)))
        val reader = Bytes(file)
        val found = checkNotNull(LineFinder(reader).find(SubtitleLine(3, 10_500, null, 37, offset)))
        assertTrue(found.simple)
        assertNull(found.duration)
        assertEquals(10_000, found.clusterTime)
        assertArrayEquals(block(3, 500, picture), found.block)
        assertEquals(2, reader.reads)
    }

    @Test
    fun `索引写错、是别的轨道、文件不完整时当作没有`() {
        val (file, offset) = file(group(3, "你好"))
        assertNull(LineFinder(Bytes(file)).find(SubtitleLine(4, 9_800, null, 37, offset)))
        assertNull(LineFinder(Bytes(file)).find(SubtitleLine(3, 9_800, null, 37, offset + 9)))
        val end = 37 + 12 + offset.toInt()
        assertNull(LineFinder(Bytes(file.copyOf(end + 4))).find(SubtitleLine(3, 9_800, null, 37, offset)))
        assertNull(LineFinder(Bytes(file.copyOf(3_000))).find(SubtitleLine(3, 9_800, null, 2_900, 0)))
    }

    @Test
    fun `索引里的位置离谱时不去读`() {
        val reader = object : PieceReader {
            override fun read(position: Long, length: Int) = throw AssertionError("$position")
            override fun cancel() = Unit
        }
        for (cluster in listOf(-100L, Long.MAX_VALUE, Long.MIN_VALUE, Long.MAX_VALUE - 20_000)) {
            assertNull(LineFinder(reader).find(SubtitleLine(3, 9_800, null, cluster, 90)))
        }
    }

    private val seekMap = object : SeekMap {
        override fun isSeekable() = true
        override fun getDurationUs() = 60_000_000L
        override fun getSeekPoints(timeUs: Long) = SeekMap.SeekPoints(SeekPoint(11_000_000, 300))
    }

    @Test
    fun `重新开始读以后才交出去，再跳时换成新的`() {
        val (file, offset) = file(group(3, "你好"))
        val readers = mutableListOf<Bytes>()
        val waiting = mutableListOf<Runnable>()
        val lines = EarlierLines(connect = { Bytes(file).also(readers::add) }, run = { waiting += it })
        lines.start("https://nas.example.com/video.mkv")
        lines.onSeekMap(seekMap)
        lines.onIndex(index(SubtitleLine(3, 9_800, 5_000, 37, offset)))

        // 没选中这条字幕
        lines.tracks = listOf(4)
        lines.move(12_000_000)
        assertEquals(0, waiting.size)

        lines.tracks = listOf(3)
        lines.move(12_000_000)
        waiting.removeAt(0).run()
        assertNull("还没从新的位置开始读", lines.take())
        lines.onRestarted(12_000_000)
        assertEquals(10_000L, lines.take()?.clusterTime)
        assertNull(lines.take())

        // 又跳走了：原来的不用再读，读到了也不要
        lines.move(13_000_000)
        lines.move(14_000_000)
        assertTrue(readers[1].cancelled)
        waiting.removeAt(0).run()
        lines.onRestarted(14_000_000)
        assertNull(lines.take())
        waiting.removeAt(0).run()
        assertEquals(10_000L, lines.take()?.clusterTime)

        // 这时没有字幕在显示，不发请求
        lines.move(20_000_000)
        assertEquals(0, waiting.size)
        assertEquals(3, readers.size)
    }

    @Test
    fun `电视上的文件不管`() {
        val lines = EarlierLines(connect = { throw AssertionError() }, run = { throw AssertionError() })
        lines.start("content://media/1")
        lines.onSeekMap(seekMap)
        lines.onIndex(index(line(8, 9, cluster = 100)))
        lines.tracks = listOf(3)
        lines.move(12_000_000)
    }

    @Test
    fun `从索引的元素里拼出字幕，别的轨道和没写位置的不要`() {
        var index: SubtitleLineIndex? = null
        val reader = SubtitleCueReader { index = it }
        reader.start(MatroskaIds.SEGMENT, 50)
        reader.integer(MatroskaIds.TIMECODE_SCALE, 1_000_000)
        reader.tracks += 3
        reader.start(MatroskaIds.CUES, 0)
        fun point(time: Long, track: Long, offset: Long?, duration: Long?) {
            reader.start(MatroskaIds.CUE_POINT, 0)
            reader.integer(MatroskaIds.CUE_TIME, time)
            reader.start(MatroskaIds.CUE_TRACK_POSITIONS, 0)
            reader.integer(MatroskaIds.CUE_TRACK, track)
            reader.integer(MatroskaIds.CUE_CLUSTER_POSITION, 100)
            offset?.let { reader.integer(MatroskaIds.CUE_RELATIVE_POSITION, it) }
            duration?.let { reader.integer(MatroskaIds.CUE_DURATION, it) }
            reader.end(MatroskaIds.CUE_TRACK_POSITIONS)
        }
        point(8_000, track = 1, offset = 7, duration = 9_000)
        point(8_000, track = 3, offset = 70, duration = 9_000)
        point(9_000, track = 3, offset = null, duration = 9_000)
        point(9_500, track = 3, offset = 90, duration = null)
        reader.end(MatroskaIds.CUES)
        val shown = checkNotNull(index).shownAt(3, 10_000_000, 10_000_000, readFrom = 151)
        assertEquals(listOf(9_500L to null, 8_000L to 9_000L), shown.map { it.time to it.duration })
        assertEquals(listOf(150L, 150L), shown.map { it.cluster })
        assertEquals(listOf(90L, 70L), shown.map { it.offset })
    }
}
