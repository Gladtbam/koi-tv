package io.github.gladtbam.koi.player.engine

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.Consumer
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.SniffFailure
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.text.CueDecoder
import androidx.media3.extractor.text.CuesWithTiming
import androidx.media3.extractor.text.SubtitleParser

/** 把 [CueTimeline] 接到 Media3 读字幕的地方。 */
internal object CueRecording {

    /** 从文件里边读边解析的字幕（片子里的 SRT、PGS，外挂的 MKS、SUP），在解析结果交给播放器时记下。 */
    fun ExtractorsFactory.recordingCues(timeline: CueTimeline): ExtractorsFactory = ExtractorsFactory {
        createExtractors().map { RecordingExtractor(it, timeline) }.toTypedArray()
    }

    /**
     * 整个文件一次解析的外挂字幕文本，在解析器这里记下：从中间开始播时，
     * 开始位置之前的字幕 Media3 解析了但不交给播放器，在后面记不到。
     */
    fun SubtitleParser.recordingCues(formatId: String?, timeline: CueTimeline): SubtitleParser =
        RecordingParser(this, formatId, timeline)

    private class RecordingParser(
        private val delegate: SubtitleParser,
        private val formatId: String?,
        private val timeline: CueTimeline,
    ) : SubtitleParser by delegate {
        override fun parse(data: ByteArray, offset: Int, length: Int, options: SubtitleParser.OutputOptions, output: Consumer<CuesWithTiming>) =
            delegate.parse(data, offset, length, options) { cues ->
                if (cues.startTimeUs != C.TIME_UNSET && cues.cues.isNotEmpty()) timeline.add(formatId, cues.startTimeUs)
                output.accept(cues)
            }
    }

    private class RecordingExtractor(
        private val delegate: Extractor,
        private val timeline: CueTimeline,
    ) : Extractor by delegate {
        override fun init(output: ExtractorOutput) = delegate.init(RecordingOutput(output, timeline))

        // Kotlin 的委托不包括 Java 接口的默认方法
        override fun getSniffFailureDetails(): List<SniffFailure> = delegate.sniffFailureDetails

        override fun getUnderlyingImplementation(): Extractor = delegate.underlyingImplementation
    }

    private class RecordingOutput(
        private val delegate: ExtractorOutput,
        private val timeline: CueTimeline,
    ) : ExtractorOutput by delegate {
        override fun track(id: Int, type: Int): TrackOutput {
            val output = delegate.track(id, type)
            return if (type == C.TRACK_TYPE_TEXT) RecordingTrackOutput(output, timeline) else output
        }
    }
}

/** 记下解析好的字幕样本的时间。没有内容的（PGS 清屏的那组）不算一句。 */
@OptIn(UnstableApi::class)
internal class RecordingTrackOutput(
    private val delegate: TrackOutput,
    private val timeline: CueTimeline,
) : TrackOutput by delegate {
    private val decoder = CueDecoder()
    private var formatId: String? = null
    private var decoded = false

    /** 刚交过来的一条样本，小的才留下来看有没有内容。 */
    private var small: ByteArray? = null

    override fun format(format: Format) {
        formatId = format.id
        decoded = format.sampleMimeType == MimeTypes.APPLICATION_MEDIA3_CUES
        delegate.format(format)
    }

    override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) {
        if (decoded) {
            small = if (length <= SMALL_SAMPLE_BYTES) data.data.copyOfRange(data.position, data.position + length) else null
        }
        delegate.sampleData(data, length, sampleDataPart)
    }

    override fun sampleMetadata(timeUs: Long, flags: Int, size: Int, offset: Int, cryptoData: TrackOutput.CryptoData?) {
        if (decoded && !isEmpty(timeUs)) timeline.add(formatId, timeUs)
        small = null
        delegate.sampleMetadata(timeUs, flags, size, offset, cryptoData)
    }

    /** 带图片或文字的样本都不小；小的才解开来看。 */
    private fun isEmpty(timeUs: Long): Boolean = small?.let { decoder.decode(timeUs, it, 0, it.size).cues.isEmpty() } == true

    private companion object {
        const val SMALL_SAMPLE_BYTES = 1024
    }
}
