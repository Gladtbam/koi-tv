package io.github.gladtbam.koi.feature.player

import androidx.annotation.OptIn
import androidx.media3.common.text.Cue
import androidx.media3.common.util.UnstableApi
import kotlin.math.abs
import kotlin.math.min

/**
 * 图形字幕（PGS、VobSub、DVB）每张图片的位置和大小，都是相对于字幕画布的比例。Media3 把画布铺满整个字幕层，
 * 画布和字幕层形状不同时，字就被拉宽或者压扁。
 *
 * 蓝光的 PGS 画布是完整的 16:9 画面（1920×1080），压片时却常把黑边裁掉：宽银幕电影成了 1920×800，
 * 4:3 的片子成了 1440×1080。字幕层和视频画面一样大，画布铺进去，字就变了形，原本在黑边里的字幕也挪进了画面。
 * 所以 16:9 的高清画布改为铺在整个屏幕上：视频居中、黑边补回来以后，正好是光盘上的样子。
 * 屏幕不是 16:9 时，按比例放进屏幕，居中。
 *
 * DVD 的 VobSub、标清 DVB 的画布（720×480、720×576）像素不是方的，铺满视频画面才对，保持原样。
 */
internal object BitmapSubtitleLayout {

    /** 一张图片在画布或屏幕上的位置和大小，都是比例：左边、上边、宽、高。 */
    data class Placement(val left: Float, val top: Float, val width: Float, val height: Float)

    /** 由图片的像素尺寸和它占画布的比例，算出画布的像素尺寸；比例无效时返回 null。 */
    fun canvasSize(
        bitmapWidth: Int,
        bitmapHeight: Int,
        widthFraction: Float,
        heightFraction: Float,
    ): Pair<Float, Float>? {
        if (bitmapWidth <= 0 || bitmapHeight <= 0 || widthFraction <= 0f || heightFraction <= 0f) return null
        return bitmapWidth / widthFraction to bitmapHeight / heightFraction
    }

    /** 16:9 的高清画布：像素是方的，代表完整的画面。 */
    fun isFullFrameCanvas(width: Float, height: Float): Boolean =
        width >= MIN_HD_WIDTH && abs(width / height - SIXTEEN_NINE) < ASPECT_TOLERANCE

    /** 把画布按比例放进 [viewWidth]×[viewHeight] 的字幕层，居中，换算 [placement]。 */
    fun fit(
        placement: Placement,
        canvasWidth: Float,
        canvasHeight: Float,
        viewWidth: Float,
        viewHeight: Float,
    ): Placement {
        val scale = min(viewWidth / canvasWidth, viewHeight / canvasHeight)
        val fittedWidth = canvasWidth * scale
        val fittedHeight = canvasHeight * scale
        val offsetX = (viewWidth - fittedWidth) / 2
        val offsetY = (viewHeight - fittedHeight) / 2
        return Placement(
            left = (offsetX + placement.left * fittedWidth) / viewWidth,
            top = (offsetY + placement.top * fittedHeight) / viewHeight,
            width = placement.width * fittedWidth / viewWidth,
            height = placement.height * fittedHeight / viewHeight,
        )
    }

    private const val SIXTEEN_NINE = 16f / 9f
    private const val ASPECT_TOLERANCE = 0.02f
    private const val MIN_HD_WIDTH = 1280f
}

/** 这张图片的画布是 16:9 的高清画布：要按左上角定位、给出占画布的比例，才算得出画布。 */
@OptIn(UnstableApi::class)
internal fun Cue.isOnFullFrameCanvas(): Boolean = fullFrameCanvas() != null

/** 把 16:9 高清画布上的图片换算到 [viewWidth]×[viewHeight] 的字幕层上，画布按比例放进去、居中。 */
@OptIn(UnstableApi::class)
internal fun Cue.fittedToFullFrame(viewWidth: Int, viewHeight: Int): Cue {
    val (canvasWidth, canvasHeight) = fullFrameCanvas() ?: return this
    val fitted = BitmapSubtitleLayout.fit(
        BitmapSubtitleLayout.Placement(left = position, top = line, width = size, height = bitmapHeight),
        canvasWidth,
        canvasHeight,
        viewWidth.toFloat(),
        viewHeight.toFloat(),
    )
    return buildUpon()
        .setPosition(fitted.left)
        .setLine(fitted.top, Cue.LINE_TYPE_FRACTION)
        .setSize(fitted.width)
        .setBitmapHeight(fitted.height)
        .build()
}

@OptIn(UnstableApi::class)
private fun Cue.fullFrameCanvas(): Pair<Float, Float>? {
    val image = bitmap ?: return null
    val anchoredAtTopLeft = positionAnchor == Cue.ANCHOR_TYPE_START && lineAnchor == Cue.ANCHOR_TYPE_START &&
        lineType == Cue.LINE_TYPE_FRACTION && position != Cue.DIMEN_UNSET && line != Cue.DIMEN_UNSET
    if (!anchoredAtTopLeft) return null
    val canvas = BitmapSubtitleLayout.canvasSize(image.width, image.height, size, bitmapHeight) ?: return null
    return canvas.takeIf { (width, height) -> BitmapSubtitleLayout.isFullFrameCanvas(width, height) }
}
