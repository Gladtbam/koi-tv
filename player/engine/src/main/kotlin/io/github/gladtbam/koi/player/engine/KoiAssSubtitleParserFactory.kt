package io.github.gladtbam.koi.player.engine

import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.text.DefaultSubtitleParserFactory
import androidx.media3.extractor.text.SubtitleParser
import io.github.peerless2012.ass.AssTrack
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

    override fun supportsFormat(format: Format): Boolean = defaults.supportsFormat(format)

    override fun getCueReplacementBehavior(format: Format): Int = defaults.getCueReplacementBehavior(format)

    override fun create(format: Format): SubtitleParser {
        if (format.sampleMimeType != MimeTypes.TEXT_SSA) return defaults.create(format)
        val track = assHandler.createTrack(format)
        format.id?.let { tracks[it] = track }
        return if (MimeTypes.VIDEO_MATROSKA.contentEquals(format.containerMimeType)) {
            AssNoOpSubtitleParser()
        } else {
            AssFullSubtitleParser(assHandler, track)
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
}
