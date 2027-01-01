package io.github.gladtbam.koi.core.model

import kotlinx.serialization.Serializable

/** 播放时在字幕面板里调的字幕大小和亮度，都是百分比。跟着电视和坐的距离走，不按剧分开记。 */
@Serializable
data class SubtitleLook(
    /**
     * ASS 对白放大或缩小到原来的多少。带定位、裁剪、绘图标签的特效字大小不变，不然会和画面对不上。
     * SRT 等文字字幕的大小在 [TextSubtitleStyle] 里设。
     */
    val assSizePercent: Int = DEFAULT_PERCENT,
    /** 画面不是 HDR 时，所有字幕的亮度。 */
    val brightnessPercent: Int = DEFAULT_PERCENT,
    /** 画面是 HDR 时，所有字幕的亮度：同样的白字比平时亮得多。没有另外调过时（包括以前存的）和平时的一样。 */
    val hdrBrightnessPercent: Int = brightnessPercent,
    /** 图形字幕（PGS 等）放大或缩小到原来的多少，分不出对白和招牌，一起变。是图片，放得越大越模糊。 */
    val bitmapSizePercent: Int = DEFAULT_PERCENT,
) {
    fun resized(steps: Int): SubtitleLook = copy(assSizePercent = assSizePercent + steps * STEP_PERCENT).coerced()

    fun bitmapResized(steps: Int): SubtitleLook =
        copy(bitmapSizePercent = bitmapSizePercent + steps * STEP_PERCENT).coerced()

    /** 画面是（[hdr]）或不是 HDR 时的亮度。 */
    fun brightness(hdr: Boolean): Int = if (hdr) hdrBrightnessPercent else brightnessPercent

    /** 只改 [hdr] 说的那一种画面的亮度，另一种不动。 */
    fun withBrightness(hdr: Boolean, percent: Int): SubtitleLook =
        if (hdr) copy(hdrBrightnessPercent = percent) else copy(brightnessPercent = percent)

    fun brightened(hdr: Boolean, steps: Int): SubtitleLook =
        withBrightness(hdr, brightness(hdr) + steps * STEP_PERCENT).coerced()

    /** 限制在能调的范围里，导入别处来的设置时用。 */
    fun coerced(): SubtitleLook = SubtitleLook(
        assSizePercent = assSizePercent.coerceIn(MIN_SIZE_PERCENT, MAX_SIZE_PERCENT),
        brightnessPercent = brightnessPercent.coerceIn(MIN_BRIGHTNESS_PERCENT, DEFAULT_PERCENT),
        hdrBrightnessPercent = hdrBrightnessPercent.coerceIn(MIN_BRIGHTNESS_PERCENT, DEFAULT_PERCENT),
        bitmapSizePercent = bitmapSizePercent.coerceIn(MIN_SIZE_PERCENT, MAX_BITMAP_SIZE_PERCENT),
    )

    companion object {
        const val DEFAULT_PERCENT = 100
        private const val STEP_PERCENT = 10
        private const val MIN_SIZE_PERCENT = 50
        private const val MAX_SIZE_PERCENT = 200

        /** 再大就糊得看不下去了。 */
        private const val MAX_BITMAP_SIZE_PERCENT = 150

        /** 再暗就看不清了。 */
        private const val MIN_BRIGHTNESS_PERCENT = 20
    }
}
