package io.github.gladtbam.koi.feature.player

import java.math.BigDecimal

/** 播放速度面板里的选项。 */
internal object PlaybackSpeeds {
    val OPTIONS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)

    /** 去掉末尾的 0：1.5 写成“1.5”，2 写成“2”。 */
    fun number(speed: Float): String = BigDecimal(speed.toString()).stripTrailingZeros().toPlainString()
}
