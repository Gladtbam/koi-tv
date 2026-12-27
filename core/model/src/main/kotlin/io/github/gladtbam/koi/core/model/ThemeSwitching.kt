package io.github.gladtbam.koi.core.model

import kotlinx.serialization.Serializable

/**
 * 深色和浅色主题怎么换，用来同步和导出。主题和方式都是存下来的名字，见设计系统里的 KoiThemeStyle 和 KoiThemeMode，
 * 这里看不到那些主题。[light] 和 [dark] 没单独选过时是空的。白天从 [dayStartHour] 点到 [dayEndHour] 点。
 *
 * 默认值要和设计系统里的一致：同步时靠它分清哪一项没改过。
 */
@Serializable
data class ThemeSwitching(
    val mode: String = "fixed",
    val light: String = "",
    val dark: String = "",
    val dayStartHour: Int = 7,
    val dayEndHour: Int = 19,
)
