package io.github.gladtbam.koi.player.engine

import android.net.Uri
import android.os.Looper
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.text.Cue
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.text.TextRenderer
import androidx.media3.extractor.DefaultExtractorInput
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import androidx.test.platform.app.InstrumentationRegistry
import io.github.peerless2012.ass.AssTrack
import io.github.peerless2012.ass.media.AssHandler
import io.github.peerless2012.ass.media.AssHandlerConfig
import io.github.peerless2012.ass.media.type.AssRenderType
import java.io.File
import java.io.InterruptedIOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 从中间开始读 MKV 时，把那时正在显示、又在开始读的位置之前的字幕补上，见 [EarlierLines]。
 *
 * 用的片子有两个 Cluster，第二个从 0.81 秒开始。ASS（轨道 3）有三句：0–1.5 秒、0.2–2 秒、0.5–2 秒；
 * SRT（轨道 4）有两句：0.1–1 秒、1.2–1.9 秒。
 */
@androidx.annotation.OptIn(UnstableApi::class)
class EarlierLinesDeviceTest {

    /** 记下每条轨道收到了哪些时间的样本，单位毫秒。 */
    private class Output : ExtractorOutput {
        val times = sortedMapOf<Int, MutableList<Long>>()
        var seekMap: SeekMap? = null

        override fun track(id: Int, type: Int): TrackOutput = object : TrackOutput {
            private val buffer = ByteArray(4096)

            override fun format(format: Format) = Unit

            override fun sampleData(input: DataReader, length: Int, allowEndOfInput: Boolean, part: Int): Int =
                input.read(buffer, 0, minOf(length, buffer.size))

            override fun sampleData(data: ParsableByteArray, length: Int, part: Int) = data.skipBytes(length)

            override fun sampleMetadata(us: Long, flags: Int, size: Int, offset: Int, crypto: TrackOutput.CryptoData?) {
                times.getOrPut(id) { mutableListOf() } += us / 1_000
            }
        }

        override fun endTracks() = Unit

        override fun seekMap(seekMap: SeekMap) {
            this.seekMap = seekMap
        }
    }

    private val file =
        InstrumentationRegistry.getInstrumentation().context.assets.open("broken-sample.mkv").use { it.readBytes() }

    private val handler =
        AssHandler(AssRenderType.OVERLAY_OPEN_GL, AssHandlerConfig(cacheSize = 8, maxRenderPixels = 640 * 360))

    @After
    fun release() = handler.release()

    private var delayUs = 0L

    private val lines = EarlierLines(connect = { reader(file) }, delayUs = { _, _ -> delayUs }, run = Runnable::run)

    private fun reader(file: ByteArray) = object : PieceReader {
        override fun read(position: Long, length: Int) =
            file.copyOfRange(position.toInt(), minOf(position.toInt() + length, file.size))

        override fun cancel() = Unit
    }

    /** 从 [from] 读到底，或者读到 [until] 为止。 */
    private fun read(extractor: Extractor, from: Long, until: () -> Boolean = { false }) {
        fun input(position: Long): DefaultExtractorInput {
            var next = position.toInt()
            val reader = DataReader { buffer, offset, length ->
                val count = minOf(length, file.size - next)
                if (count <= 0) return@DataReader C.RESULT_END_OF_INPUT
                file.copyInto(buffer, offset, next, next + count)
                next += count
                count
            }
            return DefaultExtractorInput(reader, position, file.size.toLong())
        }
        var input = input(from)
        val holder = PositionHolder()
        while (!until()) {
            when (extractor.read(input, holder)) {
                Extractor.RESULT_END_OF_INPUT -> return
                Extractor.RESULT_SEEK -> input = input(holder.position)
            }
        }
    }

    /** ASS 的样本不经过 Media3，直接交给 libass。 */
    private fun assTrack(): AssTrack {
        val tracks = AssHandler::class.java.getDeclaredField("availableTracks").apply { isAccessible = true }
        return checkNotNull((tracks.get(handler) as Map<*, *>)["$ASS"]) as AssTrack
    }

    private fun assTimes(): List<Long> = assTrack().getEvents().orEmpty().map { it.start }.sorted()

    private fun video(output: Output) = output.times.getValue(VIDEO).sorted()

    /** 打开文件，跳到 [millis] 接着读；返回跳转后各条字幕轨读到的时间。 */
    private fun subtitlesAfterSeek(millis: Long, tracks: List<Int>): Map<Int, List<Long>> {
        val output = Output()
        val fonts = PlaybackFonts(handler.ass::addFont, maxKeptBytes = 1L shl 20)
        val extractor =
            KoiMatroskaExtractor.extractorsFactory(KoiAssSubtitleParserFactory(handler), handler, fonts, lines)
                .createExtractors(Uri.EMPTY, emptyMap())
                .first { it.underlyingImplementation is KoiMatroskaExtractor }
        lines.start("http://nas.example.com/video.mkv")
        extractor.init(output)
        extractor.seek(0, 0)
        // 播放器读到索引就跳到要放的位置
        read(extractor, 0) { output.seekMap != null }
        assertEquals(emptyList<Long>(), assTimes())
        output.times.clear()
        lines.select(tracks, millis * 1_000, nothingLoaded = true)
        val start = checkNotNull(output.seekMap).getSeekPoints(millis * 1_000).first
        extractor.seek(start.position, millis * 1_000)
        read(extractor, start.position)
        // 画面的时间不受插进来的字幕影响
        assertEquals(List(if (start.timeUs > 0) 10 else 20) { start.timeUs / 1_000 + it * 100 }, video(output))
        return mapOf(ASS to assTimes(), SRT to output.times[SRT].orEmpty())
    }

    @Test
    fun 正在显示的几句补上_后面的照常() {
        assertEquals(
            mapOf(ASS to listOf(0L, 200L, 500L), SRT to listOf(1_200L)),
            subtitlesAfterSeek(1_200, listOf(ASS)),
        )
    }

    @Test
    fun 已经结束的不补_没选中的也不补() {
        // 1.6 秒时第一句已经结束
        assertEquals(
            mapOf(ASS to listOf(200L, 500L), SRT to listOf(1_200L)),
            subtitlesAfterSeek(1_600, listOf(ASS, SRT)),
        )
        assertEquals(mapOf(ASS to emptyList(), SRT to listOf(1_200L)), subtitlesAfterSeek(1_200, emptyList()))
    }

    @Test
    fun 文字字幕也补_字幕往后挪时更早的还在显示() {
        delayUs = 500_000
        assertEquals(listOf(100L, 1_200L), subtitlesAfterSeek(1_200, listOf(SRT)).getValue(SRT))
    }

    @Test
    fun 从头读起时自己会读到_不重复() {
        // 0.95 秒之前的关键帧在开头
        assertEquals(listOf(100L, 1_200L), subtitlesAfterSeek(950, listOf(SRT)).getValue(SRT))
    }

    /**
     * 用真的播放器放：每秒一个关键帧，SRT（中文）0.5–6.5 秒有一句，PGS（日文）0–5 秒有一张图。
     * 像续播一样从 3.5 秒开始，返回那时显示的字幕。文件太小，先从头放再跳的话整个都在缓冲里。
     * [fill] 为 false 时不补。[first] 是播放器自己先选的，读出轨道后才换成 [language]。
     */
    private fun cuesWhenResumed(language: String, fill: Boolean = true, first: String = language): List<Cue> {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val sample = File(context.cacheDir, "earlier-lines.mkv")
        instrumentation.context.assets.open(sample.name).use { input -> sample.outputStream().use(input::copyTo) }
        val bytes = sample.readBytes()
        // 文件很小，设备忙时可能选好字幕之前就读完了，补来的那句没有机会交出去；真的片子不会。
        // 所以选好字幕（这时那句也读来了）才放行后面的画面和字幕
        val chosen = CountDownLatch(1)
        // 前 1 KB 要用来认格式，那里已经是第一个 Cluster；末尾的索引也要先读
        val content = 1024L until bytes.indexOf(CUES_ID)
        val gated = DataSource.Factory { GatedSource(DefaultDataSource(context, false), chosen, content) }
        val lines = EarlierLines(connect = { reader(bytes) }, run = Runnable::run)
        val fonts = PlaybackFonts(handler.ass::addFont, maxKeptBytes = 1L shl 20)
        val extractors =
            KoiMatroskaExtractor.extractorsFactory(KoiAssSubtitleParserFactory(handler), handler, fonts, lines)
        val source = ProgressiveMediaSource.Factory(gated, extractors)
            .createMediaSource(MediaItem.fromUri(Uri.fromFile(sample)))
        lateinit var player: ExoPlayer
        fun <T> onPlayer(block: () -> T): T {
            var result: T? = null
            instrumentation.runOnMainSync { result = block() }
            @Suppress("UNCHECKED_CAST")
            return result as T
        }
        onPlayer {
            player = ExoPlayer.Builder(context) { _, _, _, text, _ ->
                arrayOf<Renderer>(TextRenderer(text, Looper.getMainLooper()))
            }.build()
            player.trackSelectionParameters =
                player.trackSelectionParameters.buildUpon().setPreferredTextLanguage(first).build()
            player.addListener(
                object : Player.Listener {
                    override fun onTracksChanged(tracks: Tracks) {
                        val text = tracks.groups.firstOrNull { it.type == C.TRACK_TYPE_TEXT && it.isSelected }
                        if (text?.getTrackFormat(0)?.language == language) chosen.countDown()
                        player.trackSelectionParameters =
                            player.trackSelectionParameters.buildUpon().setPreferredTextLanguage(language).build()
                    }
                },
            )
            player.setMediaSource(
                EarlierLinesSource(source, "http://nas.example.com/video.mkv".takeIf { fill }, lines),
                3_500,
            )
            player.prepare()
        }
        try {
            fun until(what: String, condition: () -> Boolean) {
                val deadline = SystemClock.uptimeMillis() + 10_000
                while (!onPlayer(condition)) {
                    if (SystemClock.uptimeMillis() >
                        deadline
                    ) {
                        throw AssertionError("没等到$what：${onPlayer { player.playerError }}")
                    }
                    SystemClock.sleep(20)
                }
            }
            until("准备好") { player.playbackState == Player.STATE_READY }
            if (fill) until("字幕") { player.currentCues.cues.isNotEmpty() } else SystemClock.sleep(1_000)
            return onPlayer { player.currentCues.cues.toList() }
        } finally {
            onPlayer { player.release() }
            sample.delete()
        }
    }

    @Test
    fun 真的播放器里_续播时马上显示正在说的那句() {
        assertEquals(listOf("早开始的一句"), cuesWhenResumed("zh").map { it.text.toString() })
        assertEquals(listOf(8 to 8), cuesWhenResumed("ja").map { it.bitmap?.width to it.bitmap?.height })
        // 应用里总是这样：先按播放器的规则选，读出轨道后换成记住的那条
        assertEquals(listOf("早开始的一句"), cuesWhenResumed("zh", first = "ja").map { it.text.toString() })
        assertEquals(listOf(8), cuesWhenResumed("ja", first = "zh").map { it.bitmap?.width })
        // 这部片子不补的话确实没有
        assertEquals(emptyList<Cue>(), cuesWhenResumed("zh", fill = false))
    }

    /** 本地文件 [upstream]，[closed] 这一段要等 [gate] 打开才读得到。 */
    private class GatedSource(
        private val upstream: DataSource,
        private val gate: CountDownLatch,
        private val closed: LongRange,
    ) : DataSource by upstream {
        private var position = 0L

        override fun open(dataSpec: DataSpec): Long {
            position = dataSpec.position
            return upstream.open(dataSpec)
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            var most = length.toLong()
            if (position < closed.first) {
                most = minOf(most, closed.first - position)
            } else if (position in closed) {
                try {
                    gate.await(10, TimeUnit.SECONDS)
                } catch (_: InterruptedException) {
                    // 跳转时播放器这样让正在读的停下
                    throw InterruptedIOException()
                }
            }
            return upstream.read(buffer, offset, most.toInt()).also { if (it > 0) position += it }
        }
    }

    /** [id] 最后一次出现的位置；文件开头的 SeekHead 里也写着它。 */
    private fun ByteArray.indexOf(id: ByteArray): Long =
        indices.last { start -> id.indices.all { getOrNull(start + it) == id[it] } }.toLong()

    private companion object {
        val CUES_ID = byteArrayOf(0x1C, 0x53, 0xBB.toByte(), 0x6B)

        const val VIDEO = 1
        const val ASS = 3
        const val SRT = 4
    }
}
