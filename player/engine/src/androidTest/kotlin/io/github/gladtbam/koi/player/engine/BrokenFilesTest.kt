package io.github.gladtbam.koi.player.engine

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.DefaultExtractorInput
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import androidx.test.platform.app.InstrumentationRegistry
import io.github.gladtbam.koi.core.testing.checkMangled
import io.github.peerless2012.ass.AssRender
import io.github.peerless2012.ass.AssTexType
import io.github.peerless2012.ass.AssTrack
import io.github.peerless2012.ass.media.AssHandler
import io.github.peerless2012.ass.media.AssHandlerConfig
import io.github.peerless2012.ass.media.type.AssRenderType
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.IOException
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 损坏的视频和字幕文件：播放器可以报错，不能卡住、占满内存，libass 也不能崩溃（那样整个应用直接退出，连错误页都没有）。
 * 要真的 libass 和安卓的图片、解压实现，所以在设备上跑。
 */
@androidx.annotation.OptIn(UnstableApi::class)
class BrokenFilesTest {

    /** 收下数据不留着，只数数。 */
    private class Output : ExtractorOutput {
        var samples = 0
        var seekMap: SeekMap? = null
        val formats = mutableListOf<Format>()

        override fun track(id: Int, type: Int): TrackOutput = object : TrackOutput {
            private val buffer = ByteArray(4096)

            override fun format(format: Format) {
                formats += format
            }

            override fun sampleData(
                input: DataReader,
                length: Int,
                allowEndOfInput: Boolean,
                sampleDataPart: Int,
            ): Int {
                val read = input.read(buffer, 0, minOf(length, buffer.size))
                if (read == C.RESULT_END_OF_INPUT && !allowEndOfInput) throw EOFException()
                return read
            }

            override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) = data.skipBytes(length)

            override fun sampleMetadata(
                timeUs: Long,
                flags: Int,
                size: Int,
                offset: Int,
                cryptoData: TrackOutput.CryptoData?,
            ) {
                samples++
            }
        }

        override fun endTracks() = Unit

        override fun seekMap(seekMap: SeekMap) {
            this.seekMap = seekMap
        }
    }

    private fun input(file: ByteArray, position: Long): DefaultExtractorInput {
        var next = position.coerceAtMost(file.size.toLong()).toInt()
        val reader = DataReader { buffer, offset, length ->
            if (next >= file.size) return@DataReader C.RESULT_END_OF_INPUT
            val count = minOf(length, file.size - next)
            file.copyInto(buffer, offset, next, next + count)
            next += count
            count
        }
        return DefaultExtractorInput(reader, position, file.size.toLong())
    }

    /** 和播放器一样读：挑出认得的解析器，读到底；中途要换位置就从那里重新打开。异常当作播放出错。 */
    private fun play(
        file: ByteArray,
        extractors: Array<Extractor>,
        output: Output = Output(),
        lines: EarlierLines? = null,
    ): Output {
        try {
            val extractor = extractors.firstOrNull { it.sniff(input(file, 0)) } ?: return output
            extractor.init(output)
            readAll(file, extractor, 0)
            val seekMap = output.seekMap
            if (seekMap != null && seekMap.isSeekable) {
                val point = seekMap.getSeekPoints(SEEK_US).first
                lines?.move(SEEK_US)
                extractor.seek(point.position, SEEK_US)
                readAll(file, extractor, point.position)
            }
            extractor.release()
        } catch (_: Exception) {
            // Media3 把读文件时的异常都变成播放错误
        } catch (e: OutOfMemoryError) {
            // 一次要的太多、分不到时也是播放错误。整部片因为一条字幕放不了就不对了
            if (e.stackTrace.any { "extractor.text" in it.className }) throw e
        }
        return output
    }

    private fun readAll(file: ByteArray, extractor: Extractor, from: Long) {
        var input = input(file, from)
        val holder = PositionHolder()
        var jumps = 0
        // 正常的一次至少往前读一点
        repeat(file.size * 4 + 10_000) {
            when (extractor.read(input, holder)) {
                Extractor.RESULT_END_OF_INPUT -> return
                Extractor.RESULT_SEEK -> {
                    if (++jumps > MAX_JUMPS) throw AssertionError("来回跳个没完")
                    input = input(file, holder.position)
                }
            }
        }
        throw AssertionError("一直读不完")
    }

    /** libass 建一次要几十毫秒，几十个文件共用一个。 */
    private class Libass {
        private var handler: AssHandler? = null
        private var render: AssRender? = null
        private var uses = 0

        fun handler(): AssHandler {
            if (uses++ % USES == 0) release()
            return handler ?: AssHandler(
                AssRenderType.OVERLAY_OPEN_GL,
                AssHandlerConfig(cacheSize = 8, maxRenderPixels = 640 * 360),
            ).also { handler = it }
        }

        fun draw(handler: AssHandler, track: AssTrack) {
            val render = render ?: handler.ass.createRender().also {
                it.setCacheLimit(100, 8)
                it.setStorageSize(640, 360)
                it.setFrameSize(640, 360)
                render = it
            }
            OversizedSubtitles().clear(track)
            render.setTrack(track)
            for (millis in longArrayOf(0, 300, 700, 1_200, 1_900)) {
                render.renderFrame(millis, AssTexType.BITMAP_ALPHA, handler.videoColorSpace)?.images
                    ?.forEach { it?.bitmap?.recycle() }
            }
            render.setTrack(null)
            AssDialogue.lines(track)
        }

        fun release() {
            render?.release()
            handler?.release()
            render = null
            handler = null
        }

        private companion object {
            const val USES = 60
        }
    }

    private val libass = Libass()

    @After
    fun release() = libass.release()

    private val sample =
        InstrumentationRegistry.getInstrumentation().context.assets.open("broken-sample.mkv").use { it.readBytes() }

    private fun playVideo(file: ByteArray): Output {
        val handler = libass.handler()
        val fonts = PlaybackFonts(handler.ass::addFont, maxKeptBytes = 1L shl 20)
        // 索引写坏时，照着它去读字幕也不能崩溃
        val reader = object : PieceReader {
            override fun read(position: Long, length: Int): ByteArray {
                require(position >= 0) { "负的位置" }
                if (position >= file.size) throw IOException()
                return file.copyOfRange(position.toInt(), minOf(position + length, file.size.toLong()).toInt())
            }

            override fun cancel() = Unit
        }
        val lines = EarlierLines(
            connect = { reader },
            // 平时在自己的线程上读，那里出了异常整个应用就崩溃
            run = { reading ->
                try {
                    reading.run()
                } catch (e: Exception) {
                    throw AssertionError(e)
                }
            },
        )
        lines.start("http://nas.example.com/video.mkv")
        lines.tracks = listOf(3, 4)
        val factory =
            KoiMatroskaExtractor.extractorsFactory(KoiAssSubtitleParserFactory(handler), handler, fonts, lines)
        return play(file, factory.createExtractors(Uri.EMPTY, emptyMap()), lines = lines)
    }

    @Test(timeout = 180_000)
    fun 损坏的MKV() {
        val whole = playVideo(sample)
        assertEquals("$whole", 4, whole.formats.size)
        assertTrue("读到 ${whole.samples} 个样本", whole.samples > 60)
        checkMangled(listOf(sample, sample), rounds = 600, slowMillis = 5_000) { playVideo(it) }
    }

    @Test(timeout = 180_000)
    fun 损坏的ASS() {
        checkMangled(listOf(ASS.toByteArray(), EVENTS.toByteArray()), rounds = 1_500, slowMillis = 5_000) { bytes ->
            val handler = libass.handler()
            val track = handler.ass.createTrack()
            track.readBuffer(bytes, 0, bytes.size)
            libass.draw(handler, track)
            track.release()
        }
    }

    /** 清掉以后还剩文字的那几句。 */
    private fun kept(vararg lines: String, header: String = EVENTS.substringBefore("Dialogue:")): List<String> {
        val track = libass.handler().ass.createTrack()
        val bytes =
            (header + lines.joinToString("") { "Dialogue: 0,0:00:00.00,0:00:05.00,Default,,0,0,0,,$it\n" })
                .toByteArray()
        track.readBuffer(bytes, 0, bytes.size)
        val events = OversizedSubtitles().run {
            clear(track)
            track.getEvents()?.mapNotNull { event -> event.text.takeIf { it.isNotEmpty() } }.orEmpty()
        }
        track.release()
        return events
    }

    @Test
    fun 大得离谱的句子不画_正常的大字和遮罩照画() {
        val normal = arrayOf(
            "你好，世界", "{\\fs300}巨大", "{\\fs20\\fscx800\\fscy800}放大",
            "{\\an7\\p1}m -640 -360 l 1280 -360 1280 720 -640 720{\\p0}",
            "{\\p1\\fscx64000\\fscy36000}m 0 0 l 1 0 1 1 0 1", "{\\p4}m 0 0 l 5120 0 5120 2880 0 2880",
            "{\\bord60\\t(0,500,\\fscx300\\fscy300)}发光",
            "{\\pos(-90000,5000)\\t(0,99999999,\\frz36000)\\clip(0,0,99999,99999)}位置和时间再大也没关系",
            "{\\fsp999999\\blur99999\\shad99999}间距",
            "{\\clip(m 0 0 l 1280 0 1280 720 0 720)}裁剪", "{\\fnSource Han 99999999\\fs+3}名字里的数",
            "正文里的数字 99999999999 不算",
            "{\\p1}m 0 0 l 99999 0 99999 2 0 2{\\p0}",
            // 裁剪图形的坐标可以是像素的几倍
            "{\\clip(4,m 3200 2100 l 4800 2100 4800 2700 3200 2700)}招牌",
            "{\\iclip(4,m 0 0 l 5120 0 5120 2880 0 2880)}招牌",
            // 字号很小、缩放很大，合起来正常；很大的缩放只用在空白上
            "{\\fs1\\fscx2800\\fscy2800}招牌", "{\\fscx3000\\fscy3000}\\h{\\fscx100\\fscy100}后面是正常的大小",
            "{\\p1\\fscx64000\\fscy3000}m 0 0 l 1 0 1 1 0 1{\\p0\\r}片尾",
            "{\\fax-1.2\\fay0.5\\frx40\\fry30}墙上的字", "{\\frz45\\p1}m 0 0 l 640 0 640 4 0 4",
            "{\\fs100\\t(0,900,\\frz360)}旋转",
            // 只写 \\p 是回到文字，后面的 Inf 不是无穷大
            "{\\p1}m 0 0 l 1 0 1 1 0 1{\\p}Information", "{\\pbo5\\pos(9,9)}Infinity",
        )
        assertEquals(normal.toList(), kept(*normal))
        val broken = arrayOf(
            "{\\fs30000}你好", "{\\fs1e28}你好", "{\\fs(99999)}你好", "{\\fs+99999}你好", "{\\fscx100000\\fscy100000}你好",
            "{\\bord20000}你好", "{\\xbord20000}你好",
            "{\\t(0,500,\\fs50000)}你好", "{\\t(0,500,\\clip(0,0,9,9)\\fs50000)}你好", "{\\t(\\fs50000)\\t(\\fs20)}你好",
            "{\\frz45\\fax500}你好", "{\\fax300\\fay300}你好", "{\\fay900\\frz30}你好",
            "{\\p1\\fscx10000\\fax-0.6\\frz10}m 0 0 l 19 0 19 1080 0 1080",
            "{\\p(1)}m 0 0 l 30000 0 30000 30000 0 30000", "{\\p 1}m 0 0 l 30000 0 30000 30000 0 30000",
            "{\\p1}m 0 0 l 30000 0 30000 30000 0 30000", "{\\p1\\bord20000}m 0 0 l 10 0 10 10",
            "{\\clip(m 0 0 l 30000 0 30000 30000 0 30000)}你好",
            "{\\iclip(1,m 0 0 l 30000 0 30000 30000 0 30000)}你好", "{\\p1\\fscx9999999\\fscy9999999}m 0 0 l 1 0 1 1 0 1",
            "{\\fs1000}四十个很大的字四十个很大的字四十个很大的字四十个很大的字",
        )
        assertEquals(listOf("还在"), kept(*broken, "还在"))
        // 样式坏了时用它的都不画，\\r 换成的样式也算
        val header = EVENTS.substringBefore("Dialogue:")
        val badStyle =
            header.replace(
                "\n\n[Events]",
                "\n" + header.lines().first {
                    it.startsWith("Style:")
                }.replace("Style: Default", "Style: 坏的").replace(",28,", ",99999,") + "\n\n[Events]",
            )
        assertEquals(listOf("还在"), kept("{\\r坏的}你好", "还在", header = badStyle))
        // 文字后面垫底色时，很大的字距会让那块底色也变得很大；正常的长句子照画，斜着的也是
        val boxed = header.replace(",0,0,1,2,1,", ",0,0,3,2,1,")
        val long = "很长的一句话，".repeat(12)
        assertEquals(
            listOf("{\\frz5}$long", "{\\fsp20\\frz10}招牌", "{\\frz45\\fs90}招牌"),
            kept(
                "{\\frz5}$long",
                "{\\fsp30000\\frz30}你好",
                "{\\fsp20\\frz10}招牌",
                "{\\t(0,500,\\fsp-30000)\\frz30}你好",
                "{\\frz45\\fs90}招牌",
                header = boxed,
            ),
        )
        // 斜着的中文没有空格就不换行，整串画成一块；有空格、\\N 的会换行，写了 \\q2 的有空格也不换
        val chinese = "没有空格的一长串字".repeat(30)
        val spaced = "every line wraps here ".repeat(12).trim()
        val sung = "一句歌词里的每个字都有自己的标签".map { "{\\k20}$it" }.joinToString("")
        assertEquals(
            listOf(chinese, "{\\frz30}$spaced", "{\\frz10}$sung", "{\\frz30}" + "短的一行\\N".repeat(20)),
            kept(
                chinese,
                "{\\frz30}$chinese",
                "{\\fax0.5}{\\frz30}{\\b1}$chinese",
                "{\\frz30}$spaced",
                "{\\frz30\\q2}$spaced $spaced",
                "{\\frz10}$sung",
                "{\\frz45\\fs170}六十个很大的字转过来没有空格不会换行",
                "{\\frz30}" + "短的一行\\N".repeat(20),
            ),
        )
        // 脚本的画面只有几个像素时，每个字都比画面大得多。只坏了宽度时字不变大，描边会
        fun screen(size: String) = header.replace("PlayResX: 640\nPlayResY: 360", size)
        for (size in listOf("PlayResX: 1\nPlayResY: 1", "PlayResX: 640\nPlayResY: 3", "PlayResX: 6")) {
            assertEquals(size, emptyList<String>(), kept("你好，世界", "{\\pos(320,180)没有配对的括号", header = screen(size)))
        }
        assertEquals(listOf("你好"), kept("你好", "{\\bord900}你好", header = screen("PlayResX: 6\nPlayResY: 360")))
        // 没写画面大小时按 384×288
        assertEquals(listOf("你好"), kept("你好", "{\\fs9999}你好", header = screen("")))
    }

    @Test(timeout = 120_000)
    fun 损坏的SUP() {
        val declared =
            Format.Builder()
                .setId("1")
                .setSampleMimeType(MimeTypes.APPLICATION_MEDIA3_CUES)
                .setCodecs(MimeTypes.APPLICATION_PGS)
                .build()
        val whole = play(sup(), arrayOf(SupExtractor(declared)))
        assertEquals(2, whole.samples)
        checkMangled(listOf(sup(), sup()), rounds = 1_500) { play(it, arrayOf(SupExtractor(declared))) }
    }

    /** 两组画面：一张 8×8 的图，和把它清掉。 */
    private fun sup(): ByteArray {
        val out = ByteArrayOutputStream()
        fun segment(millis: Int, type: Int, write: DataOutputStream.() -> Unit) {
            val body = ByteArrayOutputStream().also { DataOutputStream(it).write() }.toByteArray()
            DataOutputStream(out).run {
                writeShort(0x5047)
                writeInt(millis * 90)
                writeInt(0)
                writeByte(type)
                writeShort(body.size)
                write(body)
            }
        }
        val rle =
            ByteArrayOutputStream().apply { repeat(8) { write(byteArrayOf(0, 0x88.toByte(), 1, 0, 0)) } }.toByteArray()
        segment(500, 0x16) {
            writeShort(1920)
            writeShort(1080)
            writeByte(0x10)
            writeShort(1)
            writeByte(0x80)
            writeByte(0)
            writeByte(0)
            writeByte(1)
            writeShort(0)
            writeByte(0)
            writeByte(0)
            writeShort(100)
            writeShort(900)
        }
        segment(500, 0x17) {
            writeByte(1)
            writeByte(0)
            writeShort(100)
            writeShort(900)
            writeShort(8)
            writeShort(8)
        }
        segment(500, 0x14) {
            writeByte(0)
            writeByte(0)
            writeByte(1)
            writeByte(235)
            writeByte(128)
            writeByte(128)
            writeByte(255)
        }
        segment(500, 0x15) {
            writeShort(0)
            writeByte(0)
            writeByte(0xC0)
            writeByte(0)
            writeShort(rle.size + 4)
            writeShort(8)
            writeShort(8)
            write(rle)
        }
        segment(500, 0x80) {}
        segment(2_000, 0x16) {
            writeShort(1920)
            writeShort(1080)
            writeByte(0x10)
            writeShort(2)
            writeByte(0)
            writeByte(0)
            writeByte(0)
            writeByte(0)
        }
        segment(2_000, 0x80) {}
        return out.toByteArray()
    }

    private companion object {
        /** 这时第二个 Cluster 之前还有三句在显示。 */
        const val SEEK_US = 1_200_000L

        /** 正常的文件最多跳两三次：去读索引，再回来。 */
        const val MAX_JUMPS = 50

        const val EVENTS = "[Script Info]\nScriptType: v4.00+\nPlayResX: 640\nPlayResY: 360\n\n[V4+ Styles]\n" +
            "Format: Name, Fontname, Fontsize, PrimaryColour, SecondaryColour, OutlineColour, BackColour, Bold, " +
            "Italic, Underline, StrikeOut, ScaleX, ScaleY, " +
            "Spacing, Angle, BorderStyle, Outline, Shadow, Alignment, MarginL, MarginR, MarginV, Encoding\n" +
            "Style: Default,Noto Sans CJK,28,&H00FFFFFF,&H000000FF,&H00000000,&" +
            "H64000000,-1,0,0,0,100,100,0,0,1,2,1,2,10,10,10,1\n\n" +
            "[Events]\nFormat: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text\n" +
            "Dialogue: 0,0:00:00.00,0:00:01.50,Default,,0,0,0,,你好，{\\i1}世界{\\i0}\n" +
            "Dialogue: 1,0:00:00.20,0:00:02.00,Default,,0,0,0,,{\\pos(320,180)\\fad(100,100)\\t(0,500," +
            "\\fscx150\\blur3)\\clip(m 0 0 l 100 0 100 100)}特效{\\k20}字\n" +
            "Dialogue: 2,0:00:00.50,0:00:02.00,Default,,0,0,0,,{\\an7\\p1}m 0 0 l 50 0 50 50 0 50{\\p0}\n" +
            "Dialogue: 0,0:00:00.60,0:00:02.00,Default,,0,0,0,Scroll up;10;300;20,{\\move(0,0,640,360,0," +
            "900)\\frz45\\frx30\\bord5\\shad3\\be2\\iclip(1,m 0 0 b 10 0 20 10 30 30)}滚动\n" +
            "Dialogue: 0,0:00:01.00,0:00:02.00,Default,,0,0,0,Banner;20;0;50,{\\kf50}卡拉{\\ko30}OK{\\r\\fn思源\\fs90\\c&" +
            "HFF00&\\alpha&H80&\\N\\q2}换行\n"
        val ASS = "\uFEFF" + EVENTS + "\n[Fonts]\nfontname: a_0.ttf\n" + "!!%\"".repeat(60) + "\n"
    }
}
