package io.github.gladtbam.koi

import android.graphics.Bitmap
import android.graphics.Color

/** [FakeEmbyServer] 的片子放出来的样子：纯绿色画面，中间洋红色的 ASS 字幕。两样都看得到时返回 true。 */
internal fun Bitmap.showsFilm(): Boolean {
    val software = copy(Bitmap.Config.ARGB_8888, false)
    return software.share(GREEN) > 0.5f && software.share(MAGENTA) > 0.01f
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
