package io.github.gladtbam.koi.core.ui

import io.github.gladtbam.koi.core.model.LoadingDisplay

/** 设置和播放页的面板里都用：名字和一句说明。 */
fun loadingDisplayText(display: LoadingDisplay): Pair<Int, Int> = when (display) {
    LoadingDisplay.OFF -> R.string.ui_loading_display_off to R.string.ui_loading_display_off_detail
    LoadingDisplay.WITH_CONTROLS -> R.string.ui_loading_display_controls to R.string.ui_loading_display_controls_detail
    LoadingDisplay.ALWAYS -> R.string.ui_loading_display_always to R.string.ui_loading_display_always_detail
}
