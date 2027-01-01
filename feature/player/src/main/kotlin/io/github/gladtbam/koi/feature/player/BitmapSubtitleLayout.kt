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

    /**
     * 同时显示的几张图片放大或缩小到 [scale] 倍。各自靠着原来的地方变：贴近哪边就还贴近哪边，居中的还居中，不会出画面。
     * 原来就叠着的，或者放大后会叠在一起的（比如上下两行各一张），合在一起变，行距跟着变大。
     */
    fun resize(images: List<Placement>, scale: Float): List<Placement> {
        if (scale == 1f || images.isEmpty()) return images
        var groups = images.indices.map { listOf(it) }
        while (true) {
            val boxes = groups.map { group -> bounds(group.map(images::get)) }
            val resized = boxes.map { it.resized(scale) }
            val pair = groups.indices.firstNotNullOfOrNull { a ->
                (a + 1..groups.lastIndex).firstOrNull { b ->
                    boxes[a].overlaps(boxes[b]) || resized[a].overlaps(resized[b])
                }?.let { a to it }
            }
            if (pair == null) {
                val result = images.toMutableList()
                groups.forEachIndexed { index, group ->
                    for (image in group) result[image] = images[image].movedWith(boxes[index], resized[index])
                }
                return result
            }
            val (a, b) = pair
            groups = groups.filterIndexed { index, _ -> index != a && index != b } + listOf(groups[a] + groups[b])
        }
    }

    private fun bounds(images: List<Placement>): Placement {
        val left = images.minOf { it.left }
        val top = images.minOf { it.top }
        return Placement(
            left,
            top,
            width = images.maxOf { it.left + it.width } - left,
            height = images.maxOf { it.top + it.height } - top,
        )
    }

    /** 放大到 [scale] 倍，最多放到和画面一样宽、一样高。原来两边的空隙各占多少，变了以后还是这个比例。 */
    private fun Placement.resized(scale: Float): Placement {
        val limited = min(scale, min(1f / width, 1f / height)).coerceAtLeast(min(scale, 1f))
        fun start(at: Float, length: Float): Float {
            val room = 1f - length
            // 占满了，或者原来就有一截在画面外：以中心为准
            if (room <= 0f || at < 0f || at > room) return at + length * (1f - limited) / 2
            return at / room * (1f - length * limited)
        }
        return Placement(start(left, width), start(top, height), width * limited, height * limited)
    }

    private fun Placement.overlaps(other: Placement): Boolean =
        left < other.left + other.width && other.left < left + width &&
            top < other.top + other.height && other.top < top + height

    /** 所在的一组从 [from] 变成了 [to]，里面的每张跟着变。 */
    private fun Placement.movedWith(from: Placement, to: Placement): Placement {
        val scale = to.width / from.width
        return Placement(
            left = to.left + (left - from.left) * scale,
            top = to.top + (top - from.top) * scale,
            width = width * scale,
            height = height * scale,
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
        placement(),
        canvasWidth,
        canvasHeight,
        viewWidth.toFloat(),
        viewHeight.toFloat(),
    )
    return placedAt(fitted)
}

/** 图形字幕放大或缩小到 [scale] 倍，见 [BitmapSubtitleLayout.resize]；文字字幕不动。 */
@OptIn(UnstableApi::class)
internal fun List<Cue>.withBitmapsResized(scale: Float): List<Cue> {
    if (scale == 1f) return this
    val images = filter { it.bitmap != null && it.isPlacedFromTopLeft() && it.size > 0 && it.bitmapHeight > 0 }
    if (images.isEmpty()) return this
    val resized = images.zip(BitmapSubtitleLayout.resize(images.map { it.placement() }, scale)).toMap()
    return map { cue -> resized[cue]?.let(cue::placedAt) ?: cue }
}

@OptIn(UnstableApi::class)
private fun Cue.placement() =
    BitmapSubtitleLayout.Placement(left = position, top = line, width = size, height = bitmapHeight)

@OptIn(UnstableApi::class)
private fun Cue.placedAt(placement: BitmapSubtitleLayout.Placement): Cue = buildUpon()
    .setPosition(placement.left)
    .setLine(placement.top, Cue.LINE_TYPE_FRACTION)
    .setSize(placement.width)
    .setBitmapHeight(placement.height)
    .build()

/** 按左上角定位，位置是画布的比例：图形字幕的解析器给的都是这样。 */
@OptIn(UnstableApi::class)
private fun Cue.isPlacedFromTopLeft(): Boolean =
    positionAnchor == Cue.ANCHOR_TYPE_START && lineAnchor == Cue.ANCHOR_TYPE_START &&
        lineType == Cue.LINE_TYPE_FRACTION && position != Cue.DIMEN_UNSET && line != Cue.DIMEN_UNSET

@OptIn(UnstableApi::class)
private fun Cue.fullFrameCanvas(): Pair<Float, Float>? {
    val image = bitmap ?: return null
    if (!isPlacedFromTopLeft()) return null
    val canvas = BitmapSubtitleLayout.canvasSize(image.width, image.height, size, bitmapHeight) ?: return null
    return canvas.takeIf { (width, height) -> BitmapSubtitleLayout.isFullFrameCanvas(width, height) }
}
