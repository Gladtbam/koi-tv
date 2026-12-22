package io.github.gladtbam.koi.core.model

/**
 * 界面大小：文字、按钮和卡片一起按 [percent] 缩放，坐得远或视力不好时调大。
 * 播放时的字幕不受影响，它有自己的大小设置。
 */
enum class UiScale(val percent: Int) {
    SMALL(90),
    STANDARD(100),
    LARGE(110),
    EXTRA_LARGE(125),
}
