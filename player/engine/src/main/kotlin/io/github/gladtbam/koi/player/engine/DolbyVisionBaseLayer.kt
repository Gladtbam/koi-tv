package io.github.gladtbam.koi.player.engine

import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.container.NalUnitUtil
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.ForwardingTrackOutput
import androidx.media3.extractor.TrackOutput

/**
 * 杜比视界 Profile 7（蓝光原盘常用）在这台设备上放不了时，改放它的 HDR10 画面。
 *
 * 它的基础层就是一路完整的 HDR10 HEVC，增强层和杜比视界的参数放在普通解码器不认识、会跳过的 NAL 里。
 * 放不了的杜比视界，Media3 只有 Profile 4 和 8 会改用普通的 HEVC 解码器，Profile 7 会变成没有解码器能放的轨道。
 */
@OptIn(UnstableApi::class)
internal object DolbyVisionBaseLayer {

    private const val TAG = "DolbyVisionBaseLayer"

    /** [playable] 是这台设备能不能按杜比视界放这个格式，在解析文件的线程上调用。 */
    fun ExtractorsFactory.withDolbyVisionBaseLayer(playable: (Format) -> Boolean): ExtractorsFactory =
        wrappingOutput { Output(it, playable) }

    /** [format] 是 Profile 7 时，它的 HDR10 基础层的格式；不是时为 null。 */
    fun of(format: Format): Format? {
        if (format.sampleMimeType != MimeTypes.VIDEO_DOLBY_VISION ||
            !PROFILE_7.matches(format.codecs.orEmpty())
        ) {
            return null
        }
        return format.buildUpon()
            .setSampleMimeType(MimeTypes.VIDEO_H265)
            .setCodecs(NalUnitUtil.getH265BaseLayerCodecsString(format.initializationData))
            .build()
    }

    /** 比如 dvhe.07.06，后一段是 level。 */
    private val PROFILE_7 = Regex("dvh[e1]\\.07(\\..*)?")

    internal class Output(private val delegate: ExtractorOutput, private val playable: (Format) -> Boolean) :
        ExtractorOutput by delegate {
        override fun track(id: Int, type: Int): TrackOutput {
            val output = delegate.track(id, type)
            return if (type == C.TRACK_TYPE_VIDEO) VideoOutput(output, playable) else output
        }
    }

    private class VideoOutput(delegate: TrackOutput, private val playable: (Format) -> Boolean) :
        ForwardingTrackOutput(delegate) {
        override fun format(format: Format) {
            val baseLayer = of(format)?.takeUnless { playable(format) }
            if (baseLayer != null) {
                Log.i(
                    TAG,
                    "No decoder for ${format.codecs}, playing its HDR10 base layer ${baseLayer.codecs}",
                )
            }
            super.format(baseLayer ?: format)
        }
    }
}
