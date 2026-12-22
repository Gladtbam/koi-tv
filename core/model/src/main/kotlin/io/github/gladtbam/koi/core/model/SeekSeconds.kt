package io.github.gladtbam.koi.core.model

import kotlinx.serialization.Serializable

/** 快退、快进一次走几秒。 */
@Serializable
data class SeekSeconds(
    /** 控制栏上的后退按钮，耳机、语音和手机遥控的“快退”。 */
    val back: Int = 10,
    /** 控制栏上的前进按钮，耳机、语音和手机遥控的“快进”。 */
    val forward: Int = 30,
    /** 左右键每步，按住时在它的基础上加速。 */
    val step: Int = 10,
) {
    val backMillis: Long get() = millis(back)
    val forwardMillis: Long get() = millis(forward)
    val stepMillis: Long get() = millis(step)

    /** 导入的设置文件里可能是别的数，限制在合理的范围里。 */
    private fun millis(seconds: Int): Long = seconds.coerceIn(OPTIONS.first(), OPTIONS.last()) * 1_000L

    companion object {
        /** 设置里可以选的，从小到大。 */
        val OPTIONS = listOf(5, 10, 15, 30, 60)
    }
}
