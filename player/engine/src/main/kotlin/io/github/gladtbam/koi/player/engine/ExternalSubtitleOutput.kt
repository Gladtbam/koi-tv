package io.github.gladtbam.koi.player.engine

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.extractor.DiscardingTrackOutput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ForwardingTrackOutput
import androidx.media3.extractor.TrackOutput

/**
 * 外挂字幕是 MKS（装着字幕和字体的 Matroska 文件）时，把里面的字幕轨交给为这条外挂字幕预先声明的轨道。
 *
 * 外挂字幕在选中之前不下载，播放器先按服务器给的信息声明一条轨道（[trackId]、[format]）。
 * MKS 里只用第一条字幕轨，改成这个轨道号，ID、语言、名称也换成服务器给的：轨道对应、libass 找字幕轨都靠 ID，
 * 而 MKS 里的语言常常是 und。其他轨道丢掉。
 */
internal class ExternalSubtitleOutput(
    val delegate: ExtractorOutput,
    private val trackId: Int,
    private val format: Format,
) : ExtractorOutput by delegate {

    /** MKS 里用的那条字幕轨的轨道号。 */
    private var sourceTrackId: Int? = null

    override fun track(id: Int, type: Int): TrackOutput {
        if (type != C.TRACK_TYPE_TEXT) return DiscardingTrackOutput()
        val chosen = sourceTrackId ?: id.also { sourceTrackId = it }
        if (id != chosen) return DiscardingTrackOutput()
        return FormatOverride(delegate.track(trackId, type), format)
    }

    private class FormatOverride(delegate: TrackOutput, private val declared: Format) :
        ForwardingTrackOutput(delegate) {
        override fun format(format: Format) {
            val builder = format.buildUpon()
                .setId(declared.id)
                .setLanguage(declared.language ?: format.language)
                .setSelectionFlags(declared.selectionFlags)
                .setRoleFlags(declared.roleFlags)
            // 名称和名称列表要一起换：Format 要求名称在列表里
            if (declared.label != null) builder.setLabel(declared.label).setLabels(declared.labels)
            super.format(builder.build())
        }
    }
}
