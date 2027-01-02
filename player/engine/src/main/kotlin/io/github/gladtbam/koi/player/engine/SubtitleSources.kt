package io.github.gladtbam.koi.player.engine

import androidx.media3.common.Format
import androidx.media3.datasource.DataSource
import io.github.gladtbam.koi.core.model.FontAttachment
import io.github.gladtbam.koi.player.engine.CueRecording.recordingCues
import io.github.gladtbam.koi.player.engine.DolbyVisionBaseLayer.withDolbyVisionBaseLayer
import io.github.peerless2012.ass.media.AssHandler

/**
 * 一个播放器的字幕和字体怎么读、交给谁：MKV 里的 ASS 字幕和附件字体交给 libass，zlib 压缩的图形字幕先解压；
 * 外挂的 ASS 字幕也由 libass 解析，服务器返回的是 MKS 时连同里面的字体。
 * [fonts]、[carriedFonts] 见 [KoiPlayerFactory.create]，创建时就开始下载。
 */
internal class SubtitleSources(
    private val http: HttpSources,
    private val ass: AssHandler,
    private val parsers: KoiAssSubtitleParserFactory,
    private val trackSelector: KoiTrackSelector,
    private val delays: SubtitleDelays,
    private val secondary: SecondarySubtitles,
    fonts: List<FontAttachment>,
    carriedFonts: List<LoadedFont>,
    memoryClass: Int,
) {
    private val attachments = http.attachments()

    // 直接交给 libass，它自己有锁。经过 AssHandler 的话，建第一条字幕轨之前都先放在 Java 内存里，换播放内容时还会清掉
    val playbackFonts = PlaybackFonts(ass.ass::addFont, PlaybackFonts.maxKeptBytes(memoryClass))

    val fontLoader: SubtitleFontLoader = SubtitleFontLoader.heapBytes(memoryClass).let { heapBytes ->
        SubtitleFontLoader(fonts, carriedFonts, playbackFonts, heapBytes, ServerFontDownload(attachments, heapBytes))
    }.also { it.start() }

    val cueTimeline = CueTimeline()
    val keyFrames = KeyFrames()

    private val earlierLines = http.video().let { source ->
        EarlierLines(
            connect = { HttpPieceReader(source, it) },
            delayUs = { track, positionUs -> delayOf(track.toString()).atUs(positionUs) },
        )
    }

    /** 标记是 [trackId] 的字幕用哪个延迟。 */
    private fun delayOf(trackId: String?): SubtitleDelay =
        if (trackSelector.isSecondary(trackId)) delays.secondary else delays.primary

    /** 从 [video] 读视频，字幕照上面的来。[playsDolbyVision] 说这台设备能不能播某个杜比视界轨道。 */
    fun mediaSources(
        video: DataSource.Factory,
        bufferBytes: Int,
        playsDolbyVision: (Format) -> Boolean,
    ): KoiMediaSourceFactory = KoiMediaSourceFactory(
        videoDataSourceFactory = video,
        subtitleDataSourceFactory = http.withLocalFiles(attachments),
        extractorsFactory = KoiMatroskaExtractor.extractorsFactory(parsers, ass, playbackFonts, earlierLines)
            .recordingCues(cueTimeline)
            .withDolbyVisionBaseLayer(playsDolbyVision)
            .recordingKeyFrames(keyFrames),
        subtitleParserFactory = parsers,
        assHandler = ass,
        fonts = playbackFonts,
        cueTimeline = cueTimeline,
        earlierLines = earlierLines,
        subtitleDelay = ::delayOf,
        beforeSubtitleLoad = fontLoader::awaitLoaded,
        onSubtitleLoaded = secondary::onSubtitleLoaded,
        bufferBytes = bufferBytes,
    )
}
