package io.github.gladtbam.koi.core.model

/** 核对账号 PIN 的结果。 */
sealed interface PinCheck {
    data object Right : PinCheck

    data object Wrong : PinCheck

    /** 连着输错太多次，过 [waitMillis] 才能再试；期间输入的不核对。 */
    data class Blocked(val waitMillis: Long) : PinCheck
}
