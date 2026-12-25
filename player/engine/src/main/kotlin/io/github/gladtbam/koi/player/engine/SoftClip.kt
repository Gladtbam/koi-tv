package io.github.gladtbam.koi.player.engine

import kotlin.math.abs
import kotlin.math.sign
import kotlin.math.tanh

private const val FULL_SCALE = 32768f
private const val MAX_SAMPLE = 32767f

/** 峰值超过满幅的这个比例后开始压。 */
private const val KNEE = 0.8f

/** 把放大或叠加后的采样变回 16 位：超过满幅的峰值柔和地压住，不直接削平，不会有破音。 */
internal fun softClip(value: Float): Short {
    val level = abs(value) / FULL_SCALE
    if (level <= KNEE) return value.toInt().toShort()
    val limited = KNEE + (1 - KNEE) * tanh((level - KNEE) / (1 - KNEE))
    return (sign(value) * limited * MAX_SAMPLE).toInt().toShort()
}
