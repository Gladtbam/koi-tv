package io.github.gladtbam.koi.player.engine

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.text.Cue
import androidx.media3.common.util.Log
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.SeekPoint
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.text.CueEncoder
import androidx.media3.extractor.text.SubtitleExtractor
import androidx.media3.extractor.text.SubtitleParser

/**
 * 外挂的 PGS 字幕（.sup 文件）。Media3 没有 .sup 的解析器，这里一组组读出画面，用 [KoiPgsParser] 解码，
 * 再交给为这条外挂字幕预先声明的轨道（[declared]，见 [ExternalSubtitleOutput]）。
 *
 * 两种来源：服务器上本来就是 .sup 的外挂字幕；以及 Jellyfin 的 ASS 字幕插件把外挂 ASS 预先渲染成 .sup 返回，
 * 服务器仍说它是 ASS。后一种情况下播放器按 ASS 声明了这条轨道，字幕渲染器会用"合并"方式显示，
 * 要求每组字幕都有结束时间。所以这里每组画面读到下一组时才交出去，显示到下一组开始，"合并""替换"两种方式都对。
 *
 * .sup 没有索引，跳转用读的时候记下的位置（[SupSeekIndex]）。跳到还没读过的地方时从读到的最后一组接着读，
 * 目标时间之前就结束的画面只读不解码。
 *
 * 认出是 .sup、开始读之前调用 [onRecognized]。
 */
internal class SupExtractor(private val declared: Format, private val onRecognized: () -> Unit = {}) : Extractor {
    private val header = ByteArray(SupFormat.HEADER_SIZE)
    private val assembler = SupDisplaySetAssembler()
    private val index = SupSeekIndex()
    private val pgs = KoiPgsParser()
    private val parser = GuardedSubtitleParser(pgs)
    private val cueEncoder = CueEncoder()
    private var trackOutput: TrackOutput? = null

    /** 读到了、还不知道显示多久的那组画面。 */
    private var pending: SupDisplaySet? = null

    /** 跳转的目标时间，在它之前就结束的画面不用解码。 */
    private var seekTargetUs = Long.MIN_VALUE

    override fun sniff(input: ExtractorInput): Boolean {
        val bytes = ByteArray(SupFormat.HEADER_SIZE)
        return input.peekFully(bytes, 0, bytes.size, /* allowEndOfInput= */ true) && SupFormat.looksLikeSup(bytes)
    }

    override fun init(output: ExtractorOutput) {
        onRecognized()
        val external = ExternalSubtitleOutput(output, SubtitleExtractor.TRACK_ID, declared)
        trackOutput = external.track(0, C.TRACK_TYPE_TEXT).also {
            it.format(
                Format.Builder()
                    .setSampleMimeType(MimeTypes.APPLICATION_MEDIA3_CUES)
                    .setCodecs(MimeTypes.APPLICATION_PGS)
                    // 和 [KoiPgsParser] 一样：新的一组画面替换上一组
                    .setCueReplacementBehavior(Format.CUE_REPLACEMENT_BEHAVIOR_REPLACE)
                    .build(),
            )
        }
        external.endTracks()
        external.seekMap(IndexedSeekMap(index))
    }

    override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int {
        val position = input.position
        if (!input.readFully(header, 0, header.size, /* allowEndOfInput= */ true)) return endOfInput()
        // 不是段头说明文件坏了，后面的不读了
        val segment = SupFormat.parseHeader(header) ?: return endOfInput()
        val payload = ByteArray(segment.size)
        input.readFully(payload, 0, payload.size)
        // 接着用前面图片的那几组不能当起点，从那里读起什么都画不出来
        if (segment.type == SupFormat.SEGMENT_PCS &&
            SupFormat.startsAfresh(payload)
        ) {
            index.add(segment.timeUs, position)
        }
        assembler.add(segment, position, payload)?.let(::onDisplaySet)
        return Extractor.RESULT_CONTINUE
    }

    override fun seek(position: Long, timeUs: Long) {
        assembler.reset()
        pending = null
        pgs.reset()
        seekTargetUs = timeUs
    }

    override fun release() = Unit

    private fun onDisplaySet(set: SupDisplaySet) {
        val previous = pending
        pending = set
        if (previous != null) output(previous, set.timeUs - previous.timeUs)
    }

    private fun endOfInput(): Int {
        pending?.let { output(it, LAST_SET_DURATION_US) }
        pending = null
        return Extractor.RESULT_END_OF_INPUT
    }

    private fun output(set: SupDisplaySet, durationUs: Long) {
        // 同一时刻的几组只有最后一组看得到；目标时间之前就结束的不用解码
        if (durationUs <= 0 || set.timeUs + durationUs < seekTargetUs) {
            pgs.skip(set.data)
            return
        }
        val cues = decode(set) ?: return
        // 清屏的那组没有画面，下一组开始前上一组已经结束了，不用交出去
        if (cues.isEmpty()) return
        val sample = cueEncoder.encode(cues, durationUs)
        val track = checkNotNull(trackOutput)
        track.sampleData(ParsableByteArray(sample), sample.size)
        track.sampleMetadata(set.timeUs, C.BUFFER_FLAG_KEY_FRAME, sample.size, /* offset= */ 0, /* cryptoData= */ null)
    }

    private fun decode(set: SupDisplaySet): List<Cue>? = try {
        var cues: List<Cue> = emptyList()
        parser.parse(set.data, SubtitleParser.OutputOptions.allCues()) { cues = it.cues }
        cues
    } catch (e: RuntimeException) {
        Log.w(TAG, "Skipping a PGS display set at ${set.timeUs} us that failed to decode", e)
        null
    }

    private class IndexedSeekMap(private val index: SupSeekIndex) : SeekMap {
        override fun isSeekable(): Boolean = true

        override fun getDurationUs(): Long = C.TIME_UNSET

        override fun getSeekPoints(timeUs: Long): SeekMap.SeekPoints {
            val (pointTimeUs, position) = index.seekPoint(timeUs)
            return SeekMap.SeekPoints(SeekPoint(pointTimeUs, position))
        }
    }

    private companion object {
        const val TAG = "SupExtractor"

        /** 文件最后一组画面后面没有下一组，按这么久显示。正常的 .sup 最后一组是清屏，用不到。 */
        const val LAST_SET_DURATION_US = 5_000_000L
    }
}
