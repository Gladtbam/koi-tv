package io.github.gladtbam.koi.feature.player

import java.math.BigDecimal
import kotlin.math.roundToInt

/** 播放速度面板里能调到的速度：0.5 到 3 倍，每次 0.1。 */
internal object PlaybackSpeeds {
    private const val STEPS_PER_UNIT = 10
    private val STEPS = 5..30

    /** 比 [speed] 快一档（[direction] 为 1）或慢一档（-1），到头了就不变。按整数算，小数加多了会有误差。 */
    fun stepped(speed: Float, direction: Int): Float =
        ((speed * STEPS_PER_UNIT).roundToInt() + direction).coerceIn(STEPS) / STEPS_PER_UNIT.toFloat()

    /** 去掉末尾的 0：1.5 写成“1.5”，2 写成“2”。 */
    fun number(speed: Float): String = BigDecimal(speed.toString()).stripTrailingZeros().toPlainString()
}
