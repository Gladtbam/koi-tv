package io.github.gladtbam.koi.feature.player

import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import io.github.gladtbam.koi.core.model.PictureSize
import io.github.gladtbam.koi.player.engine.PictureCrop
import kotlin.math.roundToInt

/**
 * 画面和字幕各占多大，单位是像素，都在屏幕上居中。
 *
 * - [picture] 是视频画面，放大时可能超出屏幕；
 * - [visible] 是画面在屏幕上看得见的部分，libass 字幕按它排版；
 * - [fit] 是按原比例完整显示时画面的大小。Media3 画的字幕（SRT、图形字幕）一直放在这里，
 *   画面怎么放大、拉伸，它们都不会被裁掉，也不会变形；
 * - [bottomBar] 是对白可以用的下方黑边的高度，不用黑边时为 0。两种字幕的层都往下伸出这么多，见 [libassLayer]、[cueLayer]；
 * - [barInPicture] 是下方的黑边做进了画面里，字幕的层已经盖住了它，只要让 Media3 画的对白贴着底边放。
 *   ASS 的对白按作者定的底边距，本来就落在这种黑边里。
 */
internal data class PictureLayout(
    val picture: IntSize,
    val visible: IntSize,
    val fit: IntSize,
    val bottomBar: Int = 0,
    val barInPicture: Boolean = false,
) {

    /** libass 字幕层的高度：画面看得见的部分，加上下方的黑边。 */
    val libassLayer: IntSize get() = IntSize(visible.width, visible.height + bottomBar)

    /**
     * Media3 画的字幕所在的层。放进黑边时底边在屏幕底边；画面放大到 4/3 后还有黑边时，[fit] 比画面矮，
     * 要伸出去更多。
     */
    val cueLayer: IntSize
        get() = if (bottomBar == 0) {
            fit
        } else {
            IntSize(
                fit.width,
                fit.height + (visible.height - fit.height) / 2 + bottomBar,
            )
        }

    /** 原比例的画面高度是 [cueLayer] 的几分之几。 */
    val cueScale: Float get() = if (cueLayer.height <= 0) 1f else fit.height.toFloat() / cueLayer.height

    /** 画面和 libass 字幕层的关系。 */
    val crop: PictureCrop
        get() = if (visible.width <= 0 || visible.height <= 0 || (picture == visible && bottomBar == 0)) {
            PictureCrop.NONE
        } else {
            PictureCrop(
                width = picture.width.toFloat() / visible.width,
                height = picture.height.toFloat() / visible.height,
                bottomBar = bottomBar.toFloat() / libassLayer.height,
            )
        }

    companion object {
        /** [PictureSize.ZOOM] 放大的倍数。 */
        const val ZOOM = 4f / 3

        /** 黑边至少占屏幕高度的这么多才放字幕，大约是一行字的高度。2:1 的画面正好够。 */
        private const val MIN_BAR = 0.05f

        /**
         * [aspect] 是画面的宽高比，还不知道时为 null，先铺满屏幕。[useBottomBar] 为 true 时，
         * 上下有黑边的画面把对白放进下方的黑边；黑边太窄、放不下一行字时不放。[bars] 是量出来的、做进了画面里的黑边。
         */
        fun of(
            screen: IntSize,
            aspect: Float?,
            size: PictureSize,
            useBottomBar: Boolean = false,
            bars: BlackBars = BlackBars.NONE,
        ): PictureLayout {
            if (aspect == null || aspect <= 0f || screen.width <= 0 || screen.height <= 0) {
                return PictureLayout(
                    screen,
                    screen,
                    screen,
                )
            }
            val wider = aspect * screen.height >= screen.width
            val fit = if (wider) byWidth(screen.width, aspect) else byHeight(screen.height, aspect)
            val picture = when (size) {
                PictureSize.ORIGINAL -> fit
                PictureSize.TRIM -> bars.around(screen, aspect, fill = false)
                PictureSize.FILL -> bars.around(screen, aspect, fill = true)
                PictureSize.ZOOM -> IntSize((fit.width * ZOOM).roundToInt(), (fit.height * ZOOM).roundToInt())
                PictureSize.STRETCH -> screen
            }
            val visible = IntSize(minOf(picture.width, screen.width), minOf(picture.height, screen.height))
            val bar = screen.height - centeredTop(screen.height, visible.height) - visible.height
            val minBar = screen.height * MIN_BAR
            // 画面里的内容到哪里为止，再往下都是黑的
            val black = screen.height - (screen.height + picture.height * (1 - 2 * bars.vertical)) / 2
            return PictureLayout(
                picture = picture,
                visible = visible,
                fit = fit,
                bottomBar = if (useBottomBar && bar >= minBar) bar else 0,
                barInPicture = useBottomBar && bar < minBar && black >= minBar,
            )
        }

        /** 去掉黑边以后的内容完整放进屏幕，或者铺满屏幕（[fill]）时，连同黑边的整个画面有多大。 */
        private fun BlackBars.around(screen: IntSize, aspect: Float, fill: Boolean): IntSize {
            val width = 1 - 2 * side
            val height = 1 - 2 * vertical
            val content = aspect * width / height
            val fitsWidth = content * screen.height >= screen.width
            val size = if (fitsWidth != fill) byWidth(screen.width, content) else byHeight(screen.height, content)
            return if (this == BlackBars.NONE) {
                size
            } else {
                IntSize(
                    (size.width / width).roundToInt(),
                    (size.height / height).roundToInt(),
                )
            }
        }

        private fun byWidth(width: Int, aspect: Float) = IntSize(width, (width / aspect).roundToInt())

        private fun byHeight(height: Int, aspect: Float) = IntSize((height * aspect).roundToInt(), height)
    }
}

/**
 * 占满屏幕，内容按 [size] 从屏幕大小算出来的尺寸放，可以超出屏幕。左右居中；上边和高 [alignTo] 的内容居中时一样，
 * 不指定时上下也居中。
 */
internal fun Modifier.centered(
    alignTo: ((screen: IntSize) -> IntSize)? = null,
    size: (screen: IntSize) -> IntSize,
): Modifier = layout { measurable, constraints ->
    val screen = IntSize(constraints.maxWidth, constraints.maxHeight)
    val target = size(screen)
    val top = centeredTop(screen.height, (alignTo?.invoke(screen) ?: target).height)
    val placeable = measurable.measure(Constraints.fixed(target.width, target.height))
    layout(screen.width, screen.height) { placeable.place((screen.width - target.width) / 2, top) }
}

/** 高 [height] 的内容在屏幕上居中时，上边在哪。 */
internal fun centeredTop(screenHeight: Int, height: Int): Int = (screenHeight - height) / 2
