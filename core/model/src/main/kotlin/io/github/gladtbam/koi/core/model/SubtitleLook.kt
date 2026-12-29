package io.github.gladtbam.koi.core.model

import kotlinx.serialization.Serializable

/** 播放时在字幕面板里调的字幕大小和亮度，都是百分比。跟着电视和坐的距离走，对所有视频都用同一个值。 */
@Serializable
data class SubtitleLook(
    /**
     * ASS 对白放大或缩小到原来的多少。带定位、裁剪、绘图标签的特效字大小不变，不然会和画面对不上。
     * SRT 等文字字幕的大小在 [TextSubtitleStyle] 里设。
     */
    val assSizePercent: Int = DEFAULT_PERCENT,
    /** 所有字幕的亮度。HDR 画面里白字比平时亮得多，可以调暗。 */
    val brightnessPercent: Int = DEFAULT_PERCENT,
) {
    fun resized(steps: Int): SubtitleLook = copy(assSizePercent = assSizePercent + steps * STEP_PERCENT).coerced()

    fun brightened(steps: Int): SubtitleLook =
        copy(brightnessPercent = brightnessPercent + steps * STEP_PERCENT).coerced()

    /** 限制在能调的范围里，导入别处来的设置时用。 */
    fun coerced(): SubtitleLook = SubtitleLook(
        assSizePercent = assSizePercent.coerceIn(MIN_SIZE_PERCENT, MAX_SIZE_PERCENT),
        brightnessPercent = brightnessPercent.coerceIn(MIN_BRIGHTNESS_PERCENT, DEFAULT_PERCENT),
    )

    companion object {
        const val DEFAULT_PERCENT = 100
        private const val STEP_PERCENT = 10
        private const val MIN_SIZE_PERCENT = 50
        private const val MAX_SIZE_PERCENT = 200

        /** 再暗就看不清了。 */
        private const val MIN_BRIGHTNESS_PERCENT = 20
    }
}
