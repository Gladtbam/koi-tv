package io.github.gladtbam.koi.player.engine

import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.extractor.TrackOutput
import java.io.ByteArrayOutputStream
import java.util.zip.Deflater
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class ZlibTrackOutputTest {

    /** 记下收到的样本：每个样本的数据和 sampleMetadata 的参数。 */
    private class RecordingTrackOutput : TrackOutput {
        val data = ByteArrayOutputStream()
        val samples = mutableListOf<Triple<Long, ByteArray, Int>>()

        override fun format(format: Format) = Unit

        override fun sampleData(input: DataReader, length: Int, allowEndOfInput: Boolean, sampleDataPart: Int): Int {
            // 和 SampleQueue 一样，一次不一定读完
            val buffer = ByteArray(minOf(length, 4096))
            val read = input.read(buffer, 0, buffer.size)
            data.write(buffer, 0, read)
            return read
        }

        override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) =
            throw UnsupportedOperationException()

        override fun sampleMetadata(
            timeUs: Long,
            flags: Int,
            size: Int,
            offset: Int,
            cryptoData: TrackOutput.CryptoData?,
        ) {
            val all = data.toByteArray()
            val end = all.size - offset
            samples += Triple(timeUs, all.copyOfRange(end - size, end), flags)
        }
    }

    /** 每次最多读 [chunk] 个字节，模拟网络数据分几次到达。 */
    private class ChunkedReader(private val bytes: ByteArray, private val chunk: Int) : DataReader {
        private var position = 0
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (position == bytes.size) return C.RESULT_END_OF_INPUT
            val count = minOf(length, chunk, bytes.size - position)
            bytes.copyInto(buffer, offset, position, position + count)
            position += count
            return count
        }
    }

    private fun zlib(data: ByteArray): ByteArray {
        val deflater = Deflater()
        deflater.setInput(data)
        deflater.finish()
        val out = ByteArray(data.size + 64)
        val size = deflater.deflate(out)
        deflater.end()
        return out.copyOf(size)
    }

    /** 和真实的 PGS 一样有大段重复，压缩后小很多。 */
    private fun pgsLike(seed: Int, size: Int) =
        ByteArray(size) { i -> if (i % 97 == 0) seed.toByte() else (i / 500).toByte() }

    /** 按 MatroskaExtractor 的方式写入：反复调用直到写完一个样本。 */
    private fun TrackOutput.writeAll(bytes: ByteArray, chunk: Int) {
        val reader = ChunkedReader(bytes, chunk)
        var written = 0
        while (written < bytes.size) written += sampleData(reader, bytes.size - written, false)
    }

    @Test
    fun `inflates a sample that arrives in several reads`() {
        val recorder = RecordingTrackOutput()
        val output = ZlibTrackOutput(recorder)
        val original = pgsLike(seed = 1, size = 200_000)
        val compressed = zlib(original)

        output.writeAll(compressed, chunk = 1000)
        output.sampleMetadata(1_000_000, C.BUFFER_FLAG_KEY_FRAME, compressed.size, 0, null)

        assertEquals(1, recorder.samples.size)
        assertEquals(1_000_000L, recorder.samples[0].first)
        assertArrayEquals(original, recorder.samples[0].second)
        assertEquals(C.BUFFER_FLAG_KEY_FRAME, recorder.samples[0].third)
    }

    @Test
    fun `handles several samples of one block committed with offsets`() {
        val recorder = RecordingTrackOutput()
        val output = ZlibTrackOutput(recorder)
        val originals = listOf(pgsLike(2, 3000), pgsLike(3, 5000), pgsLike(4, 100))
        val compressed = originals.map(::zlib)

        // 先写完整个块，再按 MatroskaExtractor 的顺序逐个提交：offset 是这个样本之后的字节数
        compressed.forEach { output.writeAll(it, chunk = 700) }
        var after = compressed.sumOf { it.size }
        compressed.forEachIndexed { index, sample ->
            after -= sample.size
            output.sampleMetadata(index * 10L, 0, sample.size, after, null)
        }

        assertEquals(3, recorder.samples.size)
        originals.forEachIndexed { index, original -> assertArrayEquals(original, recorder.samples[index].second) }
        assertEquals(listOf(0L, 10L, 20L), recorder.samples.map { it.first })
    }

    @Test
    fun `drops bytes that do not belong to the committed sample`() {
        val recorder = RecordingTrackOutput()
        val output = ZlibTrackOutput(recorder)
        val original = pgsLike(5, 4000)
        val compressed = zlib(original)

        // 跳转前写了一半的样本没有提交，跳转后的新样本接在后面
        output.writeAll(compressed.copyOf(100), chunk = 64)
        output.writeAll(compressed, chunk = 512)
        output.sampleMetadata(7, 0, compressed.size, 0, null)
        output.writeAll(compressed, chunk = 4096)
        output.sampleMetadata(8, 0, compressed.size, 0, null)

        assertEquals(2, recorder.samples.size)
        assertArrayEquals(original, recorder.samples[0].second)
        assertArrayEquals(original, recorder.samples[1].second)
    }

    @Test
    fun `passes samples that are not zlib through unchanged`() {
        val recorder = RecordingTrackOutput()
        var failures = 0
        val output = ZlibTrackOutput(recorder) { failures++ }
        // PGS 的段以 0x14、0x15、0x16 等开头，不是合法的 zlib 头
        val plain = byteArrayOf(0x16, 0x00, 0x13, 0x07, 0x80.toByte(), 0x04, 0x38) + ByteArray(20) { it.toByte() }
        val truncated = zlib(pgsLike(6, 5000)).let { it.copyOf(it.size / 2) }

        output.writeAll(plain, chunk = 5)
        output.sampleMetadata(1, 0, plain.size, 0, null)
        output.writeAll(truncated, chunk = 300)
        output.sampleMetadata(2, 0, truncated.size, 0, null)

        assertArrayEquals(plain, recorder.samples[0].second)
        assertArrayEquals(truncated, recorder.samples[1].second)
        assertEquals(1, failures)
    }

    @Test
    fun `reports end of input only when allowed`() {
        val output = ZlibTrackOutput(RecordingTrackOutput())
        val empty = ChunkedReader(ByteArray(0), chunk = 10)
        assertEquals(C.RESULT_END_OF_INPUT, output.sampleData(empty, 10, true))
        runCatching { output.sampleData(empty, 10, false) }
            .onSuccess { throw AssertionError("expected EOFException") }
            .onFailure { assertEquals(java.io.EOFException::class.java, it::class.java) }
    }
}
