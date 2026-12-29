package io.github.gladtbam.koi.player.engine

import androidx.media3.common.C
import androidx.media3.common.DataReader
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PreloadedVideoTest {

    private fun bytes(value: Long, size: Int) = ByteArray(size) { (value shr (8 * (size - 1 - it))).toByte() }

    /** 一个 EBML 元素，长度用 8 个字节写；[size] 可以比内容长，表示后面还没读到。 */
    private fun element(id: Int, content: ByteArray, size: Long = content.size.toLong()): ByteArray =
        bytes(id.toLong(), (32 - Integer.numberOfLeadingZeros(id) + 7) / 8) + bytes(size or (1L shl 56), 8) + content

    private val ebml = element(MatroskaIds.EBML, ByteArray(20))

    /** Cues 放在末尾、中间是 [cluster] 字节画面的 MKV。 */
    private fun mkv(cluster: Int, cues: Int = 100): ByteArray {
        fun seekHead(position: Long) = element(
            MatroskaIds.SEEK_HEAD,
            element(
                MatroskaIds.SEEK,
                element(MatroskaIds.SEEK_ID, bytes(MatroskaIds.CUES.toLong(), 4)) + element(
                    MatroskaIds.SEEK_POSITION,
                    bytes(position, 4),
                ),
            ),
        )
        val frames = element(MatroskaIds.CLUSTER, ByteArray(cluster) { it.toByte() })
        val content = seekHead((seekHead(0).size + frames.size).toLong()) + frames + element(
            MatroskaIds.CUES,
            ByteArray(cues) { 7 },
        )
        return ebml + element(MatroskaIds.SEGMENT, content) + ByteArray(30)
    }

    private fun box(type: String, content: Int, wide: Boolean = false): ByteArray =
        (if (wide) bytes(1, 4) else bytes(content + 8L, 4)) + type.toByteArray() + (
            if (wide) {
                bytes(content + 16L, 8)
            } else {
                ByteArray(0)
            }
            ) + ByteArray(content)

    private fun reader(file: ByteArray, from: Int): DataReader {
        var next = from
        return DataReader { buffer, offset, length ->
            if (next >= file.size) return@DataReader C.RESULT_END_OF_INPUT
            val count = minOf(length, file.size - next, 1_000)
            file.copyInto(buffer, offset, next, next + count)
            next += count
            count
        }
    }

    /** 打开过的位置。 */
    private val opened = mutableListOf<Long>()
    private var closed = 0

    private fun preloader(file: ByteArray, length: Long? = null) = VideoPreloader { _, position ->
        opened += position
        OpenedFile(length ?: (file.size - position), reader(file, position.toInt())) { closed++ }
    }

    @Test
    fun `读开头和末尾的 Cues`() {
        val file = mkv(cluster = 5_000)
        val video = checkNotNull(preloader(file).load("u", headBytes = 2_000))
        val cues = file.size - 30 - 112
        assertEquals(listOf(0L, cues.toLong()), opened)
        assertEquals(2, closed)
        assertEquals(file.size.toLong(), video.length)
        assertArrayEquals(file.copyOf(2_000), video.partAt(1_999)?.bytes)
        assertNull(video.partAt(2_000))
        assertArrayEquals(file.copyOfRange(cues, cues + 112), video.partAt(cues.toLong())?.bytes)

        video.clear()
        assertNull(video.partAt(0))
    }

    @Test
    fun `索引就在开头那一段里、文件末尾没有索引时只读一次`() {
        val file = mkv(cluster = 500)
        assertEquals(file.size, preloader(file).load("u", headBytes = 100_000)?.sizeBytes)
        assertEquals(1, opened.size)
        assertNull(
            VideoIndex.position(
                ebml + element(MatroskaIds.SEGMENT, element(MatroskaIds.CLUSTER, ByteArray(9)), 90_000),
                100_000,
            ),
        )
        assertNull(VideoIndex.position(ByteArray(200) { 0x55 }, 100_000))
    }

    @Test
    fun `文件长度未知时不读`() {
        assertNull(preloader(mkv(500), length = C.LENGTH_UNSET.toLong()).load("u", 2_000))
        assertEquals(1, closed)
    }

    @Test
    fun `MP4 的 moov 在末尾时也读`() {
        val end = box("moov", content = 300)
        for (wide in listOf(false, true)) {
            opened.clear()
            val start = box("ftyp", 16) + box("free", 8) + box("mdat", 4_000, wide)
            val video = checkNotNull(preloader(start + end).load("u", headBytes = 1_000))
            assertEquals(listOf(0L, start.size.toLong()), opened)
            assertArrayEquals(end, video.partAt(start.size.toLong())?.bytes)
        }
        assertNull(VideoIndex.position(box("ftyp", 16) + box("moov", 30) + box("mdat", 60), 10_000))
    }

    @Test
    fun `文件太短、写的长度不对时不找索引，也不出错`() {
        for (size in 1..20) {
            assertEquals(size, preloader(ByteArray(size) { 'f'.code.toByte() }).load("u", headBytes = 1_000)?.sizeBytes)
        }
        // moov 的位置写在文件末尾，实际读不满它的头
        val cut = box("ftyp", 20) + box("mdat", 5_000)
        assertEquals(1_000, preloader(cut, length = cut.size + 500L).load("u", headBytes = 1_000)?.sizeBytes)
        // 64 位长度写成最大，加起来会溢出
        val huge = box("ftyp", 20) + bytes(1, 4) + "free".toByteArray() + bytes(Long.MAX_VALUE, 8) + ByteArray(100)
        assertEquals(huge.size, preloader(huge).load("u", headBytes = 1_000)?.sizeBytes)
    }

    @Test
    fun `先给内存里的，再从断开的地方接着读`() {
        val file = ByteArray(5_000) { (it / 7).toByte() }
        val part = PreloadedVideo.Part(0, file.copyOf(2_000))
        fun readAll(position: Int, length: Int = file.size - position): ByteArray {
            opened.clear()
            val source = PreloadedReader(part, position.toLong(), length.toLong()) { from ->
                opened += from
                reader(file, from.toInt())
            }
            val all = ByteArray(file.size)
            var filled = 0
            while (true) {
                val read = source.read(all, filled, minOf(300, all.size - filled).coerceAtLeast(1))
                if (read == C.RESULT_END_OF_INPUT) return all.copyOf(filled)
                filled += read
            }
        }
        assertArrayEquals(file, readAll(0))
        assertEquals(listOf(2_000L), opened)
        assertArrayEquals(file.copyOfRange(1_500, 5_000), readAll(1_500))
        // 要的都在内存里时不打开文件
        assertArrayEquals(file.copyOfRange(100, 900), readAll(100, 800))
        assertEquals(emptyList<Long>(), opened)
    }
}
