package io.github.gladtbam.koi.player.engine

import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.source.loadSingleTrackWhenSelected
import androidx.media3.exoplayer.upstream.CmcdConfiguration
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SniffFailure
import androidx.media3.extractor.text.SubtitleExtractor
import androidx.media3.extractor.text.SubtitleParser
import io.github.gladtbam.koi.player.engine.CueRecording.recordingCues
import io.github.peerless2012.ass.media.AssHandler

/**
 * 视频交给 [DefaultMediaSourceFactory]，外挂字幕自己处理：先看下载到的文件开头是什么格式。
 *
 * Jellyfin 的 ASS 字幕插件可以把外挂 ASS 连同子集字体封装成 MKS 返回，也可以预先渲染成 PGS 字幕（.sup）返回，
 * 服务器仍说它是 ASS 字幕。Media3 会把整个文件当成字幕文本解析，结果什么都不显示。所以按文件开头依次判断：
 * - MKS：用 [KoiMatroskaExtractor]，字体交给 libass，字幕轨换成预先声明的那条；
 * - .sup：用 [SupExtractor]，服务器上本来就是 .sup 的外挂字幕也走这里；
 * - 都不是：和 Media3 一样按字幕文本解析。
 *
 * 其余做法和 Media3 1.11.2 的 DefaultMediaSourceFactory 一样：外挂字幕选中后才下载，和视频合并成一个媒体源，
 * 视频在第一个，字幕按配置的顺序排在后面。合并后字幕不能拖累视频：下载得慢时视频不等它
 * （见 [SubtitleTolerantLoaders]），失败后重新下载时视频不跟着跳（见 [ExternalSubtitleSource]）。
 *
 * 字幕用 [subtitleDataSourceFactory] 下载，失败时按 [SubtitleLoadErrorHandlingPolicy] 多试几次；
 * 每条字幕开始读之前先调用 [beforeSubtitleLoad]，读完后调用 [onSubtitleLoaded]（都在读字幕的线程上）。
 */
internal class KoiMediaSourceFactory(
    videoDataSourceFactory: DataSource.Factory,
    private val subtitleDataSourceFactory: DataSource.Factory,
    extractorsFactory: ExtractorsFactory,
    private val subtitleParserFactory: SubtitleParser.Factory,
    private val assHandler: AssHandler,
    private val fonts: PlaybackFonts,
    private val cueTimeline: CueTimeline,
    private val earlierLines: EarlierLines,
    /** 标记是这个的外挂字幕现在用哪个延迟。 */
    private val subtitleDelay: (subtitleId: String?) -> SubtitleDelay,
    private val beforeSubtitleLoad: () -> Unit = {},
    private val onSubtitleLoaded: () -> Unit = {},
    private val bufferBytes: Int,
) : MediaSource.Factory {

    private val delegate = DefaultMediaSourceFactory(videoDataSourceFactory, extractorsFactory)
        .setSubtitleParserFactory(subtitleParserFactory)

    private val subtitleLoadErrorHandlingPolicy = SubtitleLoadErrorHandlingPolicy()

    override fun setDrmSessionManagerProvider(
        drmSessionManagerProvider: DrmSessionManagerProvider,
    ): MediaSource.Factory = apply { delegate.setDrmSessionManagerProvider(drmSessionManagerProvider) }

    override fun setLoadErrorHandlingPolicy(loadErrorHandlingPolicy: LoadErrorHandlingPolicy): MediaSource.Factory =
        apply { delegate.setLoadErrorHandlingPolicy(loadErrorHandlingPolicy) }

    override fun setCmcdConfigurationFactory(cmcdConfigurationFactory: CmcdConfiguration.Factory): MediaSource.Factory =
        apply { delegate.setCmcdConfigurationFactory(cmcdConfigurationFactory) }

    override fun getSupportedTypes(): IntArray = delegate.supportedTypes

    override fun createMediaSource(mediaItem: MediaItem): MediaSource =
        BackBufferSource(mergedSource(mediaItem), bufferBytes)

    private fun mergedSource(mediaItem: MediaItem): MediaSource {
        val subtitles = mediaItem.localConfiguration?.subtitleConfigurations.orEmpty()
            .map { it to it.toFormat() }
        // 有不认识的字幕格式时整个交给 Media3（Koi 只给认识的格式，不会走到这里）
        if (subtitles.isEmpty() || !subtitles.all { (_, format) -> subtitleParserFactory.supportsFormat(format) }) {
            return videoSource(mediaItem)
        }
        val video = videoSource(mediaItem.buildUpon().setSubtitleConfigurations(emptyList()).build())
        val sources = subtitles.map { (subtitle, format) -> subtitleSource(subtitle, format) }
        return MergingMediaSource(false, false, SubtitleTolerantLoaders(), video, *sources.toTypedArray())
    }

    private fun videoSource(mediaItem: MediaItem): MediaSource = EarlierLinesSource(
        delegate.createMediaSource(mediaItem),
        mediaItem.localConfiguration?.uri?.toString(),
        earlierLines,
    )

    private fun subtitleSource(subtitle: MediaItem.SubtitleConfiguration, format: Format): MediaSource {
        // 解析成 Media3 的字幕帧后交给播放器的格式，选中之前就要声明
        val declared = format.buildUpon()
            .setSampleMimeType(MimeTypes.APPLICATION_MEDIA3_CUES)
            .setCodecs(format.sampleMimeType)
            .setCueReplacementBehavior(subtitleParserFactory.getCueReplacementBehavior(format))
            .build()
        // 按顺序试探：Matroska 和 .sup 文件开头都有固定的标记，字幕文本没有
        val extractors = ExtractorsFactory {
            // 在读字幕的线程上调用，还没建任何 libass 字幕轨
            beforeSubtitleLoad()
            arrayOf(
                KoiMatroskaExtractor(
                    MatroskaSubtitleParsers(subtitleParserFactory),
                    assHandler,
                    fonts,
                    externalSubtitle = declared,
                ),
                SupExtractor(declared) { addEmptyAssTrackIfDeclaredAss(format, declared) },
                TextSubtitleExtractor { subtitleParserFactory.create(format).recordingCues(format.id, cueTimeline) },
            )
        }.recordingCues(cueTimeline).notifyingWhenRead()
        val factory = ProgressiveMediaSource.Factory(subtitleDataSourceFactory, extractors)
            .loadSingleTrackWhenSelected(SubtitleExtractor.TRACK_ID, declared)
            // .sup 边读边解码出图片；每次少读一点，免得一次解码太多组画面，在弱设备上和视频抢 CPU
            .setContinueLoadingCheckIntervalBytes(CONTINUE_LOADING_CHECK_INTERVAL_BYTES)
            .setLoadErrorHandlingPolicy(subtitleLoadErrorHandlingPolicy)
        return ExternalSubtitleSource(factory.createMediaSource(MediaItem.fromUri(subtitle.uri))) {
            subtitleDelay(subtitle.id)
        }
    }

    /**
     * 服务器说是 ASS、下载到的却是 .sup 时，libass 里没有这条字幕的轨道。libass-android 按 ASS 选中它时找不到轨道，
     * 会接着画之前选中的那条 ASS 字幕，和 .sup 的画面叠在一起。所以给它建一条空的 libass 轨道，选中后什么都不画。
     *
     * 还没有 libass 时（片子里没有别的 ASS 字幕）没有旧字幕要清掉，也就不为这个初始化 libass。
     * 片子里的 ASS 在开始播放、读文件头时就交给了 libass，外挂字幕要选中后才读，所以到这里时该有的都已经有了。
     */
    private fun addEmptyAssTrackIfDeclaredAss(format: Format, declared: Format) {
        if (format.sampleMimeType == MimeTypes.TEXT_SSA && assHandler.render != null) assHandler.createTrack(declared)
    }

    private fun ExtractorsFactory.notifyingWhenRead() = ExtractorsFactory {
        createExtractors().map { NotifyingExtractor(it, onSubtitleLoaded) }.toTypedArray<Extractor>()
    }

    /** 读到文件末尾时调用 [onRead]，这时字幕已经交给 libass 或者 Media3 了。 */
    private class NotifyingExtractor(private val delegate: Extractor, private val onRead: () -> Unit) :
        Extractor by delegate {
        override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int =
            delegate.read(input, seekPosition).also { if (it == Extractor.RESULT_END_OF_INPUT) onRead() }

        // Kotlin 的委托不包括 Java 接口的默认方法
        override fun getSniffFailureDetails(): List<SniffFailure> = delegate.sniffFailureDetails

        override fun getUnderlyingImplementation(): Extractor = delegate.underlyingImplementation
    }

    private companion object {
        const val CONTINUE_LOADING_CHECK_INTERVAL_BYTES = 256 * 1024
    }

    private fun MediaItem.SubtitleConfiguration.toFormat(): Format = Format.Builder()
        .setSampleMimeType(mimeType)
        .setLanguage(language)
        .setSelectionFlags(selectionFlags)
        .setRoleFlags(roleFlags)
        .setLabel(label)
        .setId(id)
        .build()

    /**
     * 字幕文本，和 Media3 一样交给 [SubtitleExtractor]，只是确定用它时才创建解析器：
     * libass 创建解析器时就建好字幕轨，文件其实是 MKS 时，这条轨道 ID 会被 MKS 里的字幕轨顶替。
     */
    private class TextSubtitleExtractor(private val createParser: () -> SubtitleParser) : Extractor {
        private var delegate: Extractor? = null

        // 排在最后，什么文件都接
        override fun sniff(input: ExtractorInput): Boolean = true

        override fun init(output: ExtractorOutput) {
            val extractor = SubtitleExtractor(createParser(), null)
            extractor.init(output)
            delegate = extractor
        }

        override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int =
            checkNotNull(delegate).read(input, seekPosition)

        override fun seek(position: Long, timeUs: Long) {
            delegate?.seek(position, timeUs)
        }

        override fun release() {
            delegate?.release()
        }
    }
}
