package io.github.gladtbam.koi.player.engine

import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.DefaultExtractorInput
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.text.CueDecoder
import io.github.peerless2012.ass.media.AssHandler
import io.github.peerless2012.ass.media.AssHandlerConfig
import io.github.peerless2012.ass.media.type.AssRenderType
import java.io.ByteArrayOutputStream
import java.util.zip.DeflaterOutputStream
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * 跳转以后，MKV 里的 PGS 字幕画得对不对：后面几组常常只换颜色，图片要接着前面的。
 *
 * 用的文件只有一条 PGS 字幕，每秒一组，各在一个 Cluster 里。0、1、2 秒是一段：一个点，先后是白、红、绿；
 * 3、4 秒是另一段：两个点，先后是白、蓝。
 *
 * 每组还可以各自用 zlib 压缩：mkvmerge 默认就这样，不写算法；也有写明的。
 */
@RunWith(Parameterized::class)
@androidx.annotation.OptIn(UnstableApi::class)
class PgsAfterSeekDeviceTest(private val compression: Compression) {

    enum class Compression { NONE, ZLIB_BY_DEFAULT, ZLIB_STATED }

    private fun bytes(vararg values: Int) = values.map { it.toByte() }.toByteArray()

    private fun element(id: Int, content: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        for (shift in 24 downTo 0 step 8) if (id ushr shift != 0) out.write(id ushr shift)
        out.write(bytes(0x10 or (content.size ushr 24), content.size ushr 16, content.size ushr 8, content.size))
        out.write(content)
        return out.toByteArray()
    }

    private fun element(id: Int, value: Int) = element(id, bytes(value ushr 24, value ushr 16, value ushr 8, value))

    private fun section(type: Int, vararg body: Int) = bytes(type, body.size shr 8, body.size) + bytes(*body)

    /** 一组画面。[width] 不为空时是一段的开头，给出这么宽的图片；为空时接着用前面的，只换颜色。 */
    private fun set(luma: Int, cr: Int, cb: Int, width: Int? = null): ByteArray {
        val start = section(
            0x16, 7, 0x80, 4, 56, 0x10, 0, 0, if (width != null) 0x80 else 0, 0, 0, 1, // 1920×1080
            0, 0, 0, 0, 0, 10, 0, 20,
        ) + section(0x14, 0, 0, 1, luma, cr, cb, 255)
        val dots = IntArray(width ?: 0) { 1 } + intArrayOf(0, 0)
        val picture = section(0x15, 0, 0, 0, 0xC0, 0, 0, dots.size + 4, 0, width ?: 0, 0, 1, *dots)
        return start + (if (width != null) picture else ByteArray(0)) + section(0x80)
    }

    private val file: ByteArray
    private val clusters = mutableListOf<Long>()

    init {
        val sets = listOf(
            set(235, 128, 128, width = 1),
            set(63, 240, 102),
            set(173, 26, 42),
            set(235, 128, 128, width = 2),
            set(32, 118, 240),
        )
        val track = element(TRACK_NUMBER, 1) + element(TRACK_UID, 1) + element(TRACK_TYPE, 17) +
            element(CODEC_ID, "S_HDMV/PGS".toByteArray()) + encodings()
        // 没写片长的文件不能跳转
        val info = element(MatroskaIds.TIMECODE_SCALE, 1_000_000) + element(DURATION, 5_000f.toRawBits())
        val head = element(INFO, info) + element(TRACKS, element(0xAE, track))
        val body = ByteArrayOutputStream()
        val cues = ByteArrayOutputStream()
        sets.forEachIndexed { second, set ->
            val time = element(MatroskaIds.CLUSTER_TIME, second * 1_000)
            val at = head.size + body.size()
            clusters += at.toLong()
            body.write(
                element(
                    MatroskaIds.CLUSTER,
                    time + element(MatroskaIds.SIMPLE_BLOCK, bytes(0x81, 0, 0, 0x80) + compress(set)),
                ),
            )
            val position = element(MatroskaIds.CUE_TRACK, 1) + element(MatroskaIds.CUE_CLUSTER_POSITION, at) +
                element(MatroskaIds.CUE_RELATIVE_POSITION, time.size)
            cues.write(
                element(
                    MatroskaIds.CUE_POINT,
                    element(MatroskaIds.CUE_TIME, second * 1_000) +
                        element(MatroskaIds.CUE_TRACK_POSITIONS, position),
                ),
            )
        }
        // 索引放在前面，读到画面之前就知道
        val index = element(MatroskaIds.CUES, cues.toByteArray())
        val ebml = element(0x1A45DFA3, element(0x4282, "matroska".toByteArray()))
        val shifted = shift(index)
        file = ebml + element(MatroskaIds.SEGMENT, head + shifted + body.toByteArray())
        val segment = ebml.size + 8L
        clusters.replaceAll { segment + shifted.size + it }
    }

    private fun encodings(): ByteArray {
        val algorithm = when (compression) {
            Compression.NONE -> return ByteArray(0)
            Compression.ZLIB_BY_DEFAULT -> ByteArray(0)
            Compression.ZLIB_STATED -> element(CONTENT_COMPRESSION_ALGORITHM, 0)
        }
        return element(
            CONTENT_ENCODINGS,
            element(CONTENT_ENCODING, element(CONTENT_COMPRESSION, algorithm)),
        )
    }

    private fun compress(set: ByteArray): ByteArray {
        if (compression == Compression.NONE) return set
        val out = ByteArrayOutputStream()
        DeflaterOutputStream(out).use { it.write(set) }
        return out.toByteArray()
    }

    /** 索引自己也占地方，里面写的位置都要往后挪这么多。 */
    private fun shift(index: ByteArray): ByteArray {
        val shifted = index.copyOf()
        val mark = bytes(MatroskaIds.CUE_CLUSTER_POSITION, 0x10, 0, 0, 4)
        for (at in 0..index.size - mark.size - 4) {
            if (!mark.indices.all { index[at + it] == mark[it] }) continue
            val from = at + mark.size
            val value = (0..3).fold(0) { all, byte -> all shl 8 or (index[from + byte].toInt() and 0xFF) } + index.size
            bytes(value ushr 24, value ushr 16, value ushr 8, value).copyInto(shifted, from)
        }
        return shifted
    }

    /** 每组画面的时间（秒）和画出来的每个点的颜色，没画出来时是空的。按收到的先后。 */
    private class Output : ExtractorOutput {
        val sets = mutableListOf<Pair<Int, List<String>>>()
        var seekMap: SeekMap? = null

        override fun track(id: Int, type: Int): TrackOutput = object : TrackOutput {
            private var sample = ByteArray(0)

            override fun format(format: Format) = Unit

            override fun sampleData(input: DataReader, length: Int, allowEndOfInput: Boolean, part: Int): Int =
                throw AssertionError("字幕应该已经解析过")

            override fun sampleData(data: ParsableByteArray, length: Int, part: Int) {
                val from = sample.size
                sample = sample.copyOf(from + length)
                data.readBytes(sample, from, length)
            }

            override fun sampleMetadata(us: Long, flags: Int, size: Int, offset: Int, crypto: TrackOutput.CryptoData?) {
                val cues = CueDecoder().decode(us, sample, sample.size - offset - size, size).cues
                sample = ByteArray(0)
                val pixels = cues.flatMap { cue ->
                    val bitmap = checkNotNull(cue.bitmap)
                    List(bitmap.width) { name(bitmap.getPixel(it, 0)) }
                }
                sets += (us / 1_000_000).toInt() to pixels
            }

            private fun name(color: Int): String {
                val (red, green, blue) = listOf(16, 8, 0).map { color shr it and 0xFF > 127 }
                return when {
                    red && green && blue -> "白"
                    red -> "红"
                    green -> "绿"
                    else -> "蓝"
                }
            }
        }

        override fun endTracks() = Unit

        override fun seekMap(seekMap: SeekMap) {
            this.seekMap = seekMap
        }
    }

    private val handler =
        AssHandler(AssRenderType.OVERLAY_OPEN_GL, AssHandlerConfig(cacheSize = 8, maxRenderPixels = 640 * 360))

    @After
    fun release() = handler.release()

    private val waiting = mutableListOf<Runnable>()
    private val lines = EarlierLines(connect = {
        object : PieceReader {
            override fun read(position: Long, length: Int) =
                file.copyOfRange(position.toInt(), minOf(position.toInt() + length, file.size))

            override fun cancel() = Unit
        }
    }, run = { waiting += it })

    private val output = Output()
    private val extractor = KoiMatroskaExtractor(
        MatroskaSubtitleParsers(KoiAssSubtitleParserFactory(handler)),
        handler,
        PlaybackFonts(handler.ass::addFont, maxKeptBytes = 1L shl 20),
        earlierLines = lines,
    )

    /** 从 [from] 读到底；每收到一组之后叫一次 [onSet]。 */
    private fun read(from: Long, onSet: () -> Unit = {}): List<Pair<Int, List<String>>> {
        output.sets.clear()
        var next = from.toInt()
        val reader = DataReader { buffer, offset, length ->
            // 一次一点，不然一下子就读到底了
            val count = minOf(length, 16, file.size - next)
            if (count <= 0) return@DataReader C.RESULT_END_OF_INPUT
            file.copyInto(buffer, offset, next, next + count)
            next += count
            count
        }
        var input = DefaultExtractorInput(reader, from, file.size.toLong())
        val holder = PositionHolder()
        while (true) {
            val before = output.sets.size
            when (extractor.read(input, holder)) {
                Extractor.RESULT_END_OF_INPUT -> return output.sets.toList()
                Extractor.RESULT_SEEK -> {
                    next = holder.position.toInt()
                    input = DefaultExtractorInput(reader, holder.position, file.size.toLong())
                }
            }
            if (output.sets.size > before) onSet()
        }
    }

    private fun open() {
        lines.start("http://nas.example.com/video.mkv")
        extractor.init(output)
        extractor.seek(0, 0)
        assertEquals(
            listOf(0 to listOf("白"), 1 to listOf("红"), 2 to listOf("绿"), 3 to listOf("白", "白"), 4 to listOf("蓝", "蓝")),
            read(0),
        )
    }

    /** 跳到 2.5 秒，从 2 秒的那个 Cluster 读起。 */
    private fun seek(subtitles: List<Int>, onSet: () -> Unit = {}): List<Pair<Int, List<String>>> {
        lines.select(subtitles, 2_500_000, nothingLoaded = true)
        if (onSet === NOW) waiting.forEach(Runnable::run)
        assertEquals(clusters[2], checkNotNull(output.seekMap).getSeekPoints(2_500_000).first.position)
        extractor.seek(clusters[2], 2_500_000)
        return read(clusters[2], onSet)
    }

    private val later = listOf(3 to listOf("白", "白"), 4 to listOf("蓝", "蓝"))

    @Test
    fun 跳转后不拿之前的图片来画() {
        open()
        // 2 秒的那组只换颜色，图片在前面，没去读，就不画
        assertEquals(listOf(2 to emptyList<String>()) + later, seek(emptyList()))
    }

    @Test
    fun 前面几组单独读来_接着画得出来() {
        open()
        assertEquals(
            listOf(0 to listOf("白"), 1 to listOf("红"), 2 to listOf("绿")) + later,
            seek(listOf(1), NOW),
        )
    }

    @Test
    fun 单独读来的晚到了_不影响后面的() {
        open()
        val sets = seek(listOf(1)) { if (output.sets.last().first == 3) waiting.forEach(Runnable::run) }
        assertEquals(
            listOf(2 to emptyList(), later[0], 0 to listOf("白"), 1 to listOf("红"), later[1]),
            sets,
        )
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun compressions() = Compression.entries

        /** 开始读之前就读来了。 */
        private val NOW: () -> Unit = {}

        private const val INFO = 0x1549A966
        private const val DURATION = 0x4489
        private const val TRACKS = 0x1654AE6B
        private const val TRACK_NUMBER = 0xD7
        private const val TRACK_UID = 0x73C5
        private const val TRACK_TYPE = 0x83
        private const val CONTENT_ENCODINGS = 0x6D80
        private const val CONTENT_ENCODING = 0x6240
        private const val CONTENT_COMPRESSION = 0x5034
        private const val CONTENT_COMPRESSION_ALGORITHM = 0x4254
        private const val CODEC_ID = 0x86
    }
}
