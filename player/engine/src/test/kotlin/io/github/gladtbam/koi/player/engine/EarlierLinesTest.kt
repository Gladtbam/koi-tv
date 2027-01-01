package io.github.gladtbam.koi.player.engine

import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.SeekPoint
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.DeflaterOutputStream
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
        // 字幕往后挪了 9 秒：先要 3 秒的那句，再要接下来的
        assertEquals(listOf(1, 8, 9), index.at(12, readFrom = 300, from = 3))
    }

    @Test
    fun `没写显示多久的只看最近的一句，太久以前的不要`() {
        val index = index(line(1, null, cluster = 100), line(5, null, cluster = 100), line(9, null, cluster = 300))
        assertEquals(listOf(5), index.at(8, readFrom = 300))
        assertEquals(listOf(5), index.at(15, readFrom = 300))
        assertEquals(emptyList<Int>(), index.at(16, readFrom = 300))
    }

    @Test
    fun `同时有很多句、分在各处时只要最晚开始的几处`() {
        val index = index(*Array(100) { line(it, 1_000, cluster = it * 100_000L) })
        assertEquals(listOf(99, 98, 97, 96), index.at(200, readFrom = Long.MAX_VALUE))
    }

    @Test
    fun `紧挨着的很多句都要，一次读来`() {
        val (file, offset) = file(List(50) { group(3, "第 $it 句") }.reduce(ByteArray::plus))
        val sizes = List(50) { group(3, "第 $it 句").size }
        val readers = mutableListOf<Bytes>()
        val lines = EarlierLines(connect = { Bytes(file).also(readers::add) }, run = Runnable::run)
        lines.start("https://nas.example.com/video.mkv")
        lines.onSeekMap(seekMap)
        lines.onIndex(index(*Array(50) { SubtitleLine(3, 9_800, 5_000, 37, offset + sizes.take(it).sum()) }))
        lines.select(listOf(3), 12_000_000, nothingLoaded = true)
        lines.onRestarted(12_000_000)
        val texts = generateSequence(lines::take).map { String(it.block, 4, it.block.size - 4) }.toList()
        assertEquals(List(50) { "第 $it 句" }, texts)
        assertEquals(1, readers.single().reads)
    }

    @Test
    fun `离得近的一起读，离得远的分开，往回读时不把读过的再读一遍`() {
        val file = ByteArray(1_000_000) { (it / 1_000).toByte() }
        val asked = mutableListOf<Pair<Long, Int>>()
        val reader = NearbyPieceReader(
            object : PieceReader {
                override fun read(position: Long, length: Int): ByteArray {
                    asked += position to length
                    return file.copyOfRange(position.toInt(), minOf(position.toInt() + length, file.size))
                }
                override fun cancel() = Unit
            },
            listOf(500_000, 510_000, 620_000, 100_000, 999_000),
        )
        fun check(position: Long, length: Int = 1_000) = assertArrayEquals(
            file.copyOfRange(position.toInt(), minOf(position.toInt() + length, file.size)),
            reader.read(position, length),
        )
        check(500_005)
        check(510_005)
        check(620_004)
        assertEquals(listOf(500_005L to 121_007), asked)
        check(480_000)
        assertEquals(480_000L to 1_000, asked.last())
        check(100_005)
        check(999_500)
        assertEquals(4, asked.size)
    }

    @Test
    fun `字幕往后挪了很多时，不能只要最晚开始的`() {
        val index = index(*Array(60) { line(it, 1, cluster = 100) })
        assertEquals((30..38).toList(), index.at(50, readFrom = 300, from = 30))
        // 图形字幕：30 秒的图 40 秒才清掉，挪了 5 秒，44 秒时还在显示
        val pictures = index(line(10, null, 100), line(30, null, 100), line(40, null, 100), line(43, null, 100))
        assertEquals(listOf(30, 40, 43), pictures.at(44, readFrom = 300, from = 39))
        // 太久以前的，按字幕自己的时间算
        assertEquals(listOf(30, 40, 43), pictures.at(60, readFrom = 300, from = 39))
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
    fun `前一段内容的末尾碰巧像一句字幕时，接着找真的`() {
        val (file, offset) = file(group(3, "你好"), sizeBytes = 8)
        val start = 37 + 12 + offset.toInt()
        val line = SubtitleLine(3, 9_800, null, 37, offset)
        // 从真的那句前面 6 字节开始，写成同一条轨道的 SimpleBlock。一种标着几帧合在一起，一种短得装不下开头
        val laced = byteArrayOf(0xA3.toByte(), 0x84.toByte(), 0x83.toByte(), 0, 0, 0x06)
        val short = byteArrayOf(0xA3.toByte(), 0x82.toByte(), 0x83.toByte(), 0, 0, 0)
        for (fake in listOf(laced, short)) {
            val changed = file.copyOf().also { fake.copyInto(it, start - fake.size) }
            assertArrayEquals(block(3, -200, "你好"), checkNotNull(LineFinder(Bytes(changed)).find(line)).block)
        }
        // BlockGroup 里没有 Block，不能看到它后面去
        val empty = byteArrayOf(0xA0.toByte(), 0x83.toByte(), 0x9B.toByte(), 0x81.toByte(), 0x01)
        val changed = file.copyOf().also { empty.copyInto(it, start - empty.size) }
        assertArrayEquals(block(3, -200, "你好"), checkNotNull(LineFinder(Bytes(changed)).find(line)).block)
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
        lines.select(listOf(4), 12_000_000, nothingLoaded = true)
        assertEquals(0, waiting.size)

        lines.select(listOf(3), 11_500_000, nothingLoaded = true)
        waiting.clear()
        lines.move(12_000_000)
        waiting.removeAt(0).run()
        assertNull("还没从新的位置开始读", lines.take())
        lines.onRestarted(12_000_000)
        assertEquals(10_000L, lines.take()?.clusterTime)
        assertNull(lines.take())

        // 又跳走了：原来的不用再读，读到了也不要
        lines.move(13_000_000)
        lines.move(14_000_000)
        assertTrue(readers[2].cancelled)
        waiting.removeAt(0).run()
        lines.onRestarted(14_000_000)
        assertNull(lines.take())
        waiting.removeAt(0).run()
        assertEquals(10_000L, lines.take()?.clusterTime)

        // 这时没有字幕在显示，不发请求
        lines.move(20_000_000)
        assertEquals(0, waiting.size)
        assertEquals(4, readers.size)
    }

    @Test
    fun `图形字幕要接着前面几组才画得出来时，那几组也读来，排在前面`() {
        // 每组只写开头：第 8 个字节是状态，第 11 个是几张图片
        fun set(state: Int, objects: Int) =
            byteArrayOf(0x16, 0, 19, 7, 0x80.toByte(), 4, 56, 16, 0, 0, state.toByte(), 0, 0, objects.toByte()) +
                ByteArray(8)
        for (compressed in listOf(false, true)) {
            fun sample(at: Int, bytes: ByteArray): ByteArray {
                val head = byteArrayOf(0x83.toByte(), (at shr 8).toByte(), at.toByte(), 0)
                if (!compressed) return element(MatroskaIds.SIMPLE_BLOCK, head + bytes)
                val out = ByteArrayOutputStream()
                DeflaterOutputStream(out).use { it.write(bytes) }
                return element(MatroskaIds.SIMPLE_BLOCK, head + out.toByteArray())
            }
            val sets = listOf(
                sample(0, set(0x80, 1)),
                sample(100, set(0, 0)),
                sample(200, set(0x80, 1)),
                sample(300, set(0, 1)),
                sample(400, set(0, 1)),
                sample(500, set(0, 0)),
                sample(600, set(0, 1)),
            )
            val (file, offset) = file(sets.reduce(ByteArray::plus))
            fun shownAt(seconds: Double): List<Int> {
                val lines = EarlierLines(connect = { Bytes(file) }, run = Runnable::run)
                lines.start("https://nas.example.com/video.mkv")
                lines.onSeekMap(seekMap)
                lines.onIndex(
                    index(
                        *Array(sets.size) {
                            SubtitleLine(3, 10_000L + it * 100, null, 37, offset + sets.take(it).sumOf(ByteArray::size))
                        },
                    ),
                )
                val position = (seconds * 1_000_000).toLong()
                lines.select(listOf(3), position, nothingLoaded = true)
                lines.onRestarted(position)
                return generateSequence(lines::take).map { it.block[1] * 256 + (it.block[2].toInt() and 0xFF) }.toList()
            }
            // 中间清过屏，前面给过的图片还能用
            assertEquals(listOf(200, 300, 400, 500, 600), shownAt(12.0))
            assertEquals(listOf(200, 300, 400), shownAt(10.45))
            assertEquals(listOf(200, 300), shownAt(10.35))
            // 一段的开头自己就够了，清屏的也是
            assertEquals(listOf(200), shownAt(10.25))
            assertEquals(listOf(100), shownAt(10.15))
        }
    }

    @Test
    fun `续播时先按播放器的规则选轨，读出轨道后换成记住的那条，画面不重新读`() {
        val (file, offset) = file(group(3, "你好"))
        val waiting = mutableListOf<Runnable>()
        val readers = mutableListOf<Bytes>()
        val lines = EarlierLines(connect = { Bytes(file).also(readers::add) }, run = { waiting += it })
        fun open() {
            waiting.clear()
            readers.clear()
            lines.start("https://nas.example.com/video.mkv")
            lines.onRestarted(0)
            lines.onSeekMap(seekMap)
            lines.onIndex(index(SubtitleLine(3, 9_800, 5_000, 37, offset), SubtitleLine(4, 9_800, 5_000, 37, offset)))
            lines.select(listOf(4), 12_000_000, nothingLoaded = true)
            lines.onRestarted(12_000_000)
        }
        fun readAll() = waiting.forEach(Runnable::run)

        // 画面已经开始读，还什么都没读到
        open()
        lines.select(listOf(3), 12_000_000, nothingLoaded = true)
        assertTrue(readers[0].cancelled)
        readAll()
        assertEquals(10_000L, lines.take()?.clusterTime)
        assertNull(lines.take())

        // 读到了一些
        open()
        lines.select(listOf(3), 12_000_000, nothingLoaded = false)
        assertTrue(readers[0].cancelled)
        readAll()
        assertEquals(10_000L, lines.take()?.clusterTime)

        // 加了第二条字幕，原来那条接着读；之后只换音轨，不再要一次
        open()
        lines.select(listOf(4, 3), 12_100_000, nothingLoaded = false)
        lines.select(listOf(4, 3), 12_200_000, nothingLoaded = false)
        assertEquals(listOf(false, false), readers.map { it.cancelled })
        assertEquals(2, waiting.size)

        // 已经交了一次，又要了一次：同一次读的不再交，重新读了才再交
        open()
        lines.select(listOf(3), 12_000_000, nothingLoaded = false)
        readAll()
        assertEquals(10_000L, lines.take()?.clusterTime)
        waiting.clear()
        lines.select(listOf(3), 12_000_000, nothingLoaded = true)
        readAll()
        assertNull(lines.take())
        waiting.clear()
        lines.select(listOf(3), 12_000_000, nothingLoaded = true)
        readAll()
        lines.onRestarted(12_000_000)
        assertEquals(10_000L, lines.take()?.clusterTime)

        // 放了一会儿才换的，那句已经结束了
        open()
        lines.select(listOf(3), 15_000_000, nothingLoaded = false)
        assertEquals(1, waiting.size)
    }

    @Test
    fun `两条字幕各按各的延迟`() {
        val (file, offset) = file(group(3, "你好"))
        val readers = mutableListOf<Bytes>()
        val lines = EarlierLines(
            connect = { Bytes(file).also(readers::add) },
            delayUs = { track, _ -> if (track == 4) 30_000_000 else 0 },
            run = {},
        )
        lines.start("https://nas.example.com/video.mkv")
        lines.onSeekMap(seekMap)
        // 1 秒结束的一句，延后 30 秒的那条还在显示
        lines.onIndex(index(SubtitleLine(3, 500, 500, 37, offset), SubtitleLine(4, 500, 500, 37, offset)))
        lines.select(listOf(3), 12_000_000, nothingLoaded = true)
        assertEquals(0, readers.size)
        lines.select(listOf(3, 4), 12_000_000, nothingLoaded = true)
        assertEquals(1, readers.size)
    }

    @Test
    fun `读的时候出了意外的错，不能让应用崩溃`() {
        for (error in listOf(IOException(), IllegalStateException(), OutOfMemoryError())) {
            val broken = object : PieceReader {
                override fun read(position: Long, length: Int) = throw error
                override fun cancel() = Unit
            }
            val lines = EarlierLines(connect = { broken }, run = Runnable::run)
            lines.start("https://nas.example.com/video.mkv")
            lines.onSeekMap(seekMap)
            lines.onIndex(index(SubtitleLine(3, 9_800, 5_000, 37, 90)))
            lines.select(listOf(3), 12_000_000, nothingLoaded = true)
            lines.onRestarted(12_000_000)
            assertNull(lines.take())
        }
    }

    @Test
    fun `电视上的文件不管`() {
        val lines = EarlierLines(connect = { throw AssertionError() }, run = { throw AssertionError() })
        lines.start("content://media/1")
        lines.onSeekMap(seekMap)
        lines.onIndex(index(line(8, 9, cluster = 100)))
        lines.select(listOf(3), 12_000_000, nothingLoaded = true)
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
        assertEquals(listOf(8_000L to 9_000L, 9_500L to null), shown.map { it.time to it.duration })
        assertEquals(listOf(150L, 150L), shown.map { it.cluster })
        assertEquals(listOf(70L, 90L), shown.map { it.offset })
    }
}
