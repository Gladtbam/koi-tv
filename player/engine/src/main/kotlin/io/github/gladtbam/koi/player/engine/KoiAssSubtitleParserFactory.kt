package io.github.gladtbam.koi.player.engine

import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.Consumer
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.text.CuesWithTiming
import androidx.media3.extractor.text.DefaultSubtitleParserFactory
import androidx.media3.extractor.text.SubtitleParser
import io.github.peerless2012.ass.AssTrack
import io.github.peerless2012.ass.AssVideoColorSpace
import io.github.peerless2012.ass.media.AssHandler
import io.github.peerless2012.ass.media.parser.AssFullSubtitleParser
import io.github.peerless2012.ass.media.parser.AssNoOpSubtitleParser
import java.util.concurrent.ConcurrentHashMap

/**
 * 和 libass-android 的 AssSubtitleParserFactory 做的事一样：ASS 字幕建一条 libass 字幕轨，
 * 片子里的 ASS 边读边交给 libass，解析器什么也不输出；外挂的 ASS 整个文件交给 libass。其余格式交给 Media3。
 *
 * 多做一件事：记下每条 ASS 字幕的 libass 轨道。libass-android 只渲染选中的那条，
 * 第二条字幕要 Koi 自己拿轨道去渲染（见 [SecondarySubtitles]）。
 *
 * 片子里的所有 ASS 字幕读文件时都会交给 libass，不管选没选中；外挂字幕要选中后才读。
 */
@UnstableApi
internal class KoiAssSubtitleParserFactory(private val assHandler: AssHandler) : SubtitleParser.Factory {

    private val defaults = DefaultSubtitleParserFactory()

    /** 按建轨道时的格式 ID 记下。 */
    private val tracks = ConcurrentHashMap<String, AssTrack>()

    /** 每条 ASS 字幕的颜色按哪种标准配的，见 [SubtitleColors]。 */
    private val colorSpaces = ConcurrentHashMap<AssTrack, AssVideoColorSpace>()

    /** 建轨道和 [select] 在不同的线程上，选中的那条刚好这时读到也要能显示。 */
    private val selectionLock = Any()
    private var selectedId: String? = null

    override fun supportsFormat(format: Format): Boolean = defaults.supportsFormat(format)

    override fun getCueReplacementBehavior(format: Format): Int = defaults.getCueReplacementBehavior(format)

    override fun create(format: Format): SubtitleParser {
        when (format.sampleMimeType) {
            MimeTypes.TEXT_SSA -> Unit
            MimeTypes.APPLICATION_PGS -> return GuardedSubtitleParser(defaults.create(format), isPgs = true)
            MimeTypes.APPLICATION_VOBSUB, MimeTypes.APPLICATION_DVBSUBS -> return GuardedSubtitleParser(
                defaults.create(format),
                isPgs = false,
            )
            else -> return defaults.create(format)
        }
        // 几条外挂字幕会同时在不同的线程上读，而 libass-android 记轨道的表不能同时改
        val track = synchronized(assHandler) { assHandler.createTrack(format) }
        format.id?.let { id ->
            synchronized(selectionLock) {
                tracks[id] = track
                if (id == selectedId) assHandler.render?.setTrack(track)
            }
        }
        return if (MimeTypes.VIDEO_MATROSKA.contentEquals(format.containerMimeType)) {
            // 文件头单独存着，每句对白边读边来
            format.initializationData.lastOrNull()?.let { colorSpaces[track] = SubtitleColors.subtitleSpace(it) }
            AssNoOpSubtitleParser()
        } else {
            WholeFileParser(AssFullSubtitleParser(assHandler, track), track)
        }
    }

    /**
     * 选中了 ID 为 [formatId] 的 ASS 字幕，没选 ASS 时为 null。外挂字幕这时才开始读，读到之前 libass-android
     * 会一直画原来那条，所以先什么也不画。
     */
    fun select(formatId: String?) {
        val id = formatId?.substringAfter(':')
        synchronized(selectionLock) {
            selectedId = id
            if (id != null) assHandler.render?.setTrack(tracks[id])
        }
    }

    /**
     * 播放器里 ID 为 [formatId] 的字幕对应的 libass 轨道；不是 ASS、或者还没读到时为 null。
     * 播放器合并多个来源时会在 ID 前加上来源序号（`1:3`），和 libass-android 一样取冒号后面的部分来比。
     */
    fun track(formatId: String?): AssTrack? {
        val id = formatId?.substringAfter(':') ?: return null
        return tracks[id]
    }

    /** [track] 的颜色按哪种标准配的；还没读到时为 null。 */
    fun colorSpace(track: AssTrack?): AssVideoColorSpace? = track?.let(colorSpaces::get)

    /** 外挂的 ASS：整个文件交给 libass 之前先看文件头。 */
    private inner class WholeFileParser(private val delegate: SubtitleParser, private val track: AssTrack) :
        SubtitleParser by delegate {
        override fun parse(
            data: ByteArray,
            offset: Int,
            length: Int,
            outputOptions: SubtitleParser.OutputOptions,
            output: Consumer<CuesWithTiming>,
        ) {
            colorSpaces[track] = SubtitleColors.subtitleSpace(data, offset, length)
            delegate.parse(data, offset, length, outputOptions, output)
        }

        // Java 接口的默认方法不会自动转给 delegate
        override fun reset() = delegate.reset()
    }
}

/** 是不是 ASS 字幕。Media3 解析过的字幕，原来的格式写在 codecs 里。 */
internal val Format.isAss: Boolean get() = sampleMimeType == MimeTypes.TEXT_SSA || codecs == MimeTypes.TEXT_SSA
