package io.github.gladtbam.koi.core.model

/** 播放页画面的亮度，百分比：电视调到最暗还是刺眼时，由 Koi 再压暗。只能调暗，不能调亮。 */
object PictureBrightness {
    const val DEFAULT_PERCENT = 100
    const val STEP_PERCENT = 10

    /** 再暗就看不清面板、调不回来了。 */
    const val MIN_PERCENT = 20

    /** 从 [percent] 起调亮（[steps] 为正）或调暗几档。 */
    fun stepped(percent: Int, steps: Int): Int = coerced(percent + steps * STEP_PERCENT)

    /** 限制在能调的范围里，导入别处来的设置时用。 */
    fun coerced(percent: Int): Int = percent.coerceIn(MIN_PERCENT, DEFAULT_PERCENT)
}
