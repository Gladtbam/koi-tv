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
import androidx.media3.extractor.text.SubtitleExtractor
import androidx.media3.extractor.text.SubtitleParser
import io.github.peerless2012.ass.media.AssHandler
import io.github.peerless2012.ass.media.parser.AssSubtitleParserFactory

/**
 * 视频交给 [DefaultMediaSourceFactory]，外挂字幕自己处理：先看下载到的是不是 Matroska 文件。
 *
 * Jellyfin 的 ASS 字幕子集化插件可以把外挂 ASS 连同子集字体封装成 MKS 返回，服务器仍说它是 ASS 字幕。
 * Media3 会把整个文件当成字幕文本交给 libass，结果什么都不显示。这里是 MKS 就用 [KoiMatroskaExtractor]，
 * 字体交给 libass，字幕轨换成预先声明的那条；不是就和 Media3 一样按字幕文本解析。
 *
 * 其余做法和 Media3 1.11.1 的 DefaultMediaSourceFactory 一样：外挂字幕选中后才下载，和视频合并成一个媒体源，
 * 视频在第一个，字幕按配置的顺序排在后面。
 */
internal class KoiMediaSourceFactory(
    private val dataSourceFactory: DataSource.Factory,
    extractorsFactory: ExtractorsFactory,
    private val subtitleParserFactory: AssSubtitleParserFactory,
    private val assHandler: AssHandler,
) : MediaSource.Factory {

    private val delegate = DefaultMediaSourceFactory(dataSourceFactory, extractorsFactory)
        .setSubtitleParserFactory(subtitleParserFactory)

    private var loadErrorHandlingPolicy: LoadErrorHandlingPolicy? = null

    override fun setDrmSessionManagerProvider(drmSessionManagerProvider: DrmSessionManagerProvider): MediaSource.Factory =
        apply { delegate.setDrmSessionManagerProvider(drmSessionManagerProvider) }

    override fun setLoadErrorHandlingPolicy(loadErrorHandlingPolicy: LoadErrorHandlingPolicy): MediaSource.Factory =
        apply {
            delegate.setLoadErrorHandlingPolicy(loadErrorHandlingPolicy)
            this.loadErrorHandlingPolicy = loadErrorHandlingPolicy
        }

    override fun setCmcdConfigurationFactory(cmcdConfigurationFactory: CmcdConfiguration.Factory): MediaSource.Factory =
        apply { delegate.setCmcdConfigurationFactory(cmcdConfigurationFactory) }

    override fun getSupportedTypes(): IntArray = delegate.supportedTypes

    override fun createMediaSource(mediaItem: MediaItem): MediaSource {
        val subtitles = mediaItem.localConfiguration?.subtitleConfigurations.orEmpty()
            .map { it to it.toFormat() }
        // 有不认识的字幕格式时整个交给 Media3（Koi 只给认识的格式，不会走到这里）
        if (subtitles.isEmpty() || !subtitles.all { (_, format) -> subtitleParserFactory.supportsFormat(format) }) {
            return delegate.createMediaSource(mediaItem)
        }
        val video = delegate.createMediaSource(mediaItem.buildUpon().setSubtitleConfigurations(emptyList()).build())
        val sources = subtitles.map { (subtitle, format) -> subtitleSource(subtitle, format) }
        return MergingMediaSource(video, *sources.toTypedArray())
    }

    private fun subtitleSource(subtitle: MediaItem.SubtitleConfiguration, format: Format): MediaSource {
        // 解析成 Media3 的字幕帧后交给播放器的格式，选中之前就要声明
        val declared = format.buildUpon()
            .setSampleMimeType(MimeTypes.APPLICATION_MEDIA3_CUES)
            .setCodecs(format.sampleMimeType)
            .setCueReplacementBehavior(subtitleParserFactory.getCueReplacementBehavior(format))
            .build()
        // 按顺序试探：Matroska 文件开头有固定的标记，字幕文本没有
        val extractors = ExtractorsFactory {
            arrayOf(
                KoiMatroskaExtractor(subtitleParserFactory, assHandler, externalSubtitle = declared),
                TextSubtitleExtractor(format, subtitleParserFactory),
            )
        }
        val factory = ProgressiveMediaSource.Factory(dataSourceFactory, extractors)
            .loadSingleTrackWhenSelected(SubtitleExtractor.TRACK_ID, declared)
        loadErrorHandlingPolicy?.let(factory::setLoadErrorHandlingPolicy)
        return factory.createMediaSource(MediaItem.fromUri(subtitle.uri))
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
    private class TextSubtitleExtractor(
        private val format: Format,
        private val parserFactory: SubtitleParser.Factory,
    ) : Extractor {
        private var delegate: Extractor? = null

        // 排在最后，什么文件都接
        override fun sniff(input: ExtractorInput): Boolean = true

        override fun init(output: ExtractorOutput) {
            val extractor = SubtitleExtractor(parserFactory.create(format), null)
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
