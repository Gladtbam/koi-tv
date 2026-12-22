package io.github.gladtbam.koi.player.engine

import io.github.gladtbam.koi.core.model.DialogueBoost
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.tanh

/**
 * 对白增强：抬高中置声道，档位高时再压低其他声道，系统把多声道混成立体声后对白就更突出；功放接收多声道 PCM 时也有效。
 * 没有中置声道的（立体声、四声道）不处理。改档位时在几十毫秒内渐变过去，不会有咔哒声；中置声道抬高后的峰值柔和地压住，不削波。
 * 处理 16 位 PCM，就地修改。播放线程上用，[level] 可以在别的线程上改。
 */
internal class DialogueBooster {

    @Volatile
    var level: DialogueBoost = DialogueBoost.OFF

    private var channels = 0
    private var rampPerFrame = 1f
    private var centerGain = 1f
    private var otherGain = 1f

    /** 没有中置声道（[hasCenter]）的不用处理。 */
    fun configure(sampleRate: Int, channelCount: Int) {
        channels = channelCount
        rampPerFrame = 1 / (sampleRate * RAMP_SECONDS)
        reset()
    }

    /** 跳转、换流之后不用渐变。 */
    fun reset() {
        centerGain = centerTarget(level)
        otherGain = otherTarget(level)
    }

    /** 处理 [samples] 的前 [length] 个采样（各声道交错排列）。 */
    fun process(samples: ShortArray, length: Int) {
        val centerTarget = centerTarget(level)
        val otherTarget = otherTarget(level)
        if (centerGain == 1f && otherGain == 1f && centerTarget == 1f && otherTarget == 1f) return
        for (base in 0..length - channels step channels) {
            centerGain = approach(centerGain, centerTarget)
            otherGain = approach(otherGain, otherTarget)
            for (c in 0 until channels) {
                val sample = samples[base + c]
                samples[base + c] = if (c == CENTER) softClip(sample * centerGain) else (sample * otherGain).toInt().toShort()
            }
        }
    }

    private fun approach(value: Float, target: Float): Float = when {
        value < target -> minOf(value + rampPerFrame, target)
        value > target -> maxOf(value - rampPerFrame, target)
        else -> value
    }

    private fun softClip(value: Float): Short {
        val level = abs(value) / FULL_SCALE
        if (level <= KNEE) return value.toInt().toShort()
        val limited = KNEE + (1 - KNEE) * tanh((level - KNEE) / (1 - KNEE))
        return (sign(value) * limited * MAX_SAMPLE).toInt().toShort()
    }

    companion object {
        /** Android 的声道顺序里中置总是第三个（左前、右前、中置……）；四声道是左右前、左右后，没有中置。 */
        fun hasCenter(channelCount: Int): Boolean = channelCount == 3 || channelCount >= 5

        private const val CENTER = 2
        private const val FULL_SCALE = 32768f
        private const val MAX_SAMPLE = 32767f

        /** 峰值超过满幅的这个比例后开始压。 */
        private const val KNEE = 0.8f

        /** 增益变化 1 倍用的时间。 */
        private const val RAMP_SECONDS = 0.05f

        private fun decibels(value: Float): Float = 10f.pow(value / 20)

        // 中置比其他声道多 3、6、9 dB
        private val CENTER_GAINS = mapOf(DialogueBoost.LOW to decibels(3f), DialogueBoost.MEDIUM to decibels(5f), DialogueBoost.HIGH to decibels(6f))
        private val OTHER_GAINS = mapOf(DialogueBoost.MEDIUM to decibels(-1f), DialogueBoost.HIGH to decibels(-3f))

        private fun centerTarget(level: DialogueBoost) = CENTER_GAINS[level] ?: 1f
        private fun otherTarget(level: DialogueBoost) = OTHER_GAINS[level] ?: 1f
    }
}

/** 把 [DialogueBooster] 接进 Media3 的音频输出，只处理解码出来的多声道 PCM，直通给功放的杜比、DTS 不经过这里。 */
internal class DialogueBoostAudioProcessor : Pcm16AudioProcessor() {
    private val booster = DialogueBooster()

    var level: DialogueBoost
        get() = booster.level
        set(value) {
            booster.level = value
        }

    override fun supports(channelCount: Int): Boolean = DialogueBooster.hasCenter(channelCount)

    override fun configure(sampleRate: Int, channelCount: Int) = booster.configure(sampleRate, channelCount)

    override fun process(samples: ShortArray, length: Int) = booster.process(samples, length)

    override fun restart() = booster.reset()
}
