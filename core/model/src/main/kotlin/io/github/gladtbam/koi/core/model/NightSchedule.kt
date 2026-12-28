package io.github.gladtbam.koi.core.model

import kotlinx.serialization.Serializable

/**
 * “夜间自动调整”：每天 [startHour] 点到 [endHour] 点播放时，把画面调暗到 [brightnessPercent]，[nightMode] 时打开夜间模式。
 * 平时就更暗、已经开着夜间模式的，保持平时的。
 */
@Serializable
data class NightSchedule(
    val enabled: Boolean = false,
    val startHour: Int = DEFAULT_START,
    val endHour: Int = DEFAULT_END,
    val brightnessPercent: Int = 60,
    val nightMode: Boolean = true,
) {
    /** [hour] 点在不在这段时间里，可以跨过零点。 */
    fun covers(hour: Int): Boolean =
        if (startHour < endHour) hour in startHour until endHour else hour >= startHour || hour < endHour

    /** 从别处读来的，超出范围的改到范围里。 */
    fun coerced() = copy(
        startHour = startHour.takeIf { it in STARTS } ?: DEFAULT_START,
        endHour = endHour.takeIf { it in ENDS } ?: DEFAULT_END,
        brightnessPercent = PictureBrightness.coerced(brightnessPercent),
    )

    companion object {
        private const val DEFAULT_START = 22
        private const val DEFAULT_END = 7

        /** 设置里可以从几点开始、到几点结束，按先后排好。两段不重叠。 */
        val STARTS: List<Int> = (18..23) + (0..3)
        val ENDS: List<Int> = (4..11).toList()
    }
}
