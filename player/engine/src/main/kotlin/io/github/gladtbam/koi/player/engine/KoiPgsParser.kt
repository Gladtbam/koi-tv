package io.github.gladtbam.koi.player.engine

import android.graphics.Bitmap
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.text.Cue
import androidx.media3.common.util.Consumer
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.text.CuesWithTiming
import androidx.media3.extractor.text.SubtitleParser

/** PGS 图形字幕，用 [PgsDecoder] 解码，代替 Media3 的 PgsParser。 */
@OptIn(UnstableApi::class)
internal class KoiPgsParser : SubtitleParser {
    private val decoder = PgsDecoder()

    override fun getCueReplacementBehavior(): Int = Format.CUE_REPLACEMENT_BEHAVIOR_REPLACE

    override fun parse(
        data: ByteArray,
        offset: Int,
        length: Int,
        outputOptions: SubtitleParser.OutputOptions,
        output: Consumer<CuesWithTiming>,
    ) {
        val cues = decoder.decode(data, offset, length).map(::cue)
        output.accept(CuesWithTiming(cues, /* startTimeUs= */ C.TIME_UNSET, /* durationUs= */ C.TIME_UNSET))
    }

    /** 这一组不用显示，只记住里面的图片和调色板，后面的几组可能要用。 */
    fun skip(data: ByteArray) {
        decoder.decode(data, 0, data.size, render = false)
    }

    override fun reset() = decoder.reset()

    /** 见 [PgsDecoder.fillFrom]。 */
    fun fillFrom(earlier: KoiPgsParser) = decoder.fillFrom(earlier.decoder)

    private fun cue(image: PgsImage): Cue = Cue.Builder()
        .setBitmap(Bitmap.createBitmap(image.pixels, image.width, image.height, Bitmap.Config.ARGB_8888))
        .setPosition(image.x.toFloat() / image.planeWidth)
        .setPositionAnchor(Cue.ANCHOR_TYPE_START)
        .setLine(image.y.toFloat() / image.planeHeight, Cue.LINE_TYPE_FRACTION)
        .setLineAnchor(Cue.ANCHOR_TYPE_START)
        .setSize(image.width.toFloat() / image.planeWidth)
        .setBitmapHeight(image.height.toFloat() / image.planeHeight)
        .build()
}
