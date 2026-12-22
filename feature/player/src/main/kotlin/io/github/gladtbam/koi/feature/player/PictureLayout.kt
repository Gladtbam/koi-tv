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
 *   画面怎么放大、拉伸，它们都不会被裁掉，也不会变形。
 */
internal data class PictureLayout(val picture: IntSize, val visible: IntSize, val fit: IntSize) {

    /** 画面被屏幕裁掉了多少。 */
    val crop: PictureCrop
        get() = if (picture == visible || visible.width <= 0 || visible.height <= 0) {
            PictureCrop.NONE
        } else {
            PictureCrop(picture.width.toFloat() / visible.width, picture.height.toFloat() / visible.height)
        }

    companion object {
        /** [PictureSize.ZOOM] 放大的倍数。 */
        const val ZOOM = 4f / 3

        /** [aspect] 是画面的宽高比，还不知道时为 null，先铺满屏幕。 */
        fun of(screen: IntSize, aspect: Float?, size: PictureSize): PictureLayout {
            if (aspect == null || aspect <= 0f || screen.width <= 0 || screen.height <= 0) return PictureLayout(screen, screen, screen)
            val wider = aspect * screen.height >= screen.width
            val fit = if (wider) byWidth(screen.width, aspect) else byHeight(screen.height, aspect)
            val picture = when (size) {
                PictureSize.ORIGINAL -> fit
                PictureSize.FILL -> if (wider) byHeight(screen.height, aspect) else byWidth(screen.width, aspect)
                PictureSize.ZOOM -> IntSize((fit.width * ZOOM).roundToInt(), (fit.height * ZOOM).roundToInt())
                PictureSize.STRETCH -> screen
            }
            val visible = IntSize(minOf(picture.width, screen.width), minOf(picture.height, screen.height))
            return PictureLayout(picture, visible, fit)
        }

        private fun byWidth(width: Int, aspect: Float) = IntSize(width, (width / aspect).roundToInt())

        private fun byHeight(height: Int, aspect: Float) = IntSize((height * aspect).roundToInt(), height)
    }
}

/** 占满屏幕，内容按 [size] 从屏幕大小算出来的尺寸居中放，可以超出屏幕。 */
internal fun Modifier.centered(size: (screen: IntSize) -> IntSize): Modifier = layout { measurable, constraints ->
    val screen = IntSize(constraints.maxWidth, constraints.maxHeight)
    val target = size(screen)
    val placeable = measurable.measure(Constraints.fixed(target.width, target.height))
    layout(screen.width, screen.height) {
        placeable.place((screen.width - target.width) / 2, (screen.height - target.height) / 2)
    }
}
