package io.github.gladtbam.koi.core.data

import kotlinx.serialization.Serializable

/** 屏保怎么放。用哪些媒体库的图每个账号各有各的，见 [HomeLayout.screensaverExcluded]。 */
@Serializable
data class ScreensaverSettings(
    /** 一张图显示多久。 */
    val slideSeconds: Int = 20,
    val showTitle: Boolean = true,
    /** 没有图可放时总是显示时钟，免得以为电视坏了。 */
    val showClock: Boolean = true,
) {
    /** 导入的文件可能被改过，存的不是能选的值时用最接近的。 */
    internal fun coerced() = copy(slideSeconds = SLIDE_SECONDS.minBy { kotlin.math.abs(it.toLong() - slideSeconds) })

    companion object {
        val SLIDE_SECONDS = listOf(10, 20, 30, 60, 300)
    }
}
