package io.github.gladtbam.koi.core.model

/**
 * 页面离屏幕四周多远，按屏幕宽和高的百分比。默认留出电视的安全区：有些电视会把画面四周裁掉一圈（过扫描）。
 * 再小的话，卡片选中时放大的部分和边框就到屏幕外面去了。
 */
object ScreenMargin {
    const val DEFAULT = 5
    val RANGE = 2..10
}
