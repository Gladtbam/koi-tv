package io.github.gladtbam.koi

import android.graphics.Bitmap
import android.graphics.Color

/** [FakeEmbyServer] 的片子放出来的样子：纯绿色画面，中间洋红色的 ASS 字幕。屏幕上这两样各占多少。 */
internal class FilmPicture(private val video: Float, private val subtitle: Float) {

    /** 两样都看得到。 */
    val isComplete: Boolean get() = video > 0.5f && subtitle > 0.01f

    /** 只有画面，一点字幕都没有。 */
    val isVideoOnly: Boolean get() = video > 0.5f && subtitle == 0f

    override fun toString() = "画面占 %.1f%%，字幕占 %.1f%%".format(video * 100, subtitle * 100)
}

internal fun Bitmap.filmPicture(): FilmPicture {
    val software = copy(Bitmap.Config.ARGB_8888, false)
    return FilmPicture(video = software.share(GREEN), subtitle = software.share(MAGENTA))
}

/** 画面里接近 [color] 的占多少，隔几个像素看一个。 */
private fun Bitmap.share(color: Int): Float {
    var matching = 0
    var total = 0
    for (y in 0 until height step STEP) {
        for (x in 0 until width step STEP) {
            total++
            if (getPixel(x, y).isCloseTo(color)) matching++
        }
    }
    return matching / total.toFloat()
}

/** 视频解码出来的颜色有一点偏差。 */
private fun Int.isCloseTo(color: Int): Boolean = listOf(Color::red, Color::green, Color::blue)
    .all { channel -> kotlin.math.abs(channel(this) - channel(color)) < TOLERANCE }

private val GREEN = Color.rgb(0, 160, 0)
private val MAGENTA = Color.rgb(255, 0, 255)
private const val TOLERANCE = 40
private const val STEP = 8
