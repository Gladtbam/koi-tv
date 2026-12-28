package io.github.gladtbam.koi.player.engine

import kotlin.math.PI
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.tan

/**
 * 量一段声音从头到现在的响度（LUFS），按 ITU-R BS.1770：先滤波模拟人耳的灵敏度，再算各声道加权的能量，
 * 去掉安静的部分后取平均。安静到 [QUIETEST] 以下的不算，标准里是 -70：片头常有很轻的环境声，刚开始量时会被它带偏。
 *
 * 只在播放线程上用。每 0.1 秒算一次，每次看最近 0.4 秒；各段响度记成直方图，片子多长占的内存都一样。
 */
internal class LoudnessMeter {
    private var channels = 0
    private var stepFrames = 1
    private var weights = DoubleArray(0)
    private var shelf = Biquad.IDENTITY
    private var highPass = Biquad.IDENTITY

    /** 每个声道两级滤波器各两个状态。 */
    private var states = DoubleArray(0)

    /** 正在攒的这 0.1 秒：加权后的能量和帧数。 */
    private var energy = 0.0
    private var frames = 0

    /** 最近几个 0.1 秒的平均能量，[next] 是下一个写到哪。 */
    private val recent = DoubleArray(STEPS_PER_WINDOW)
    private var next = 0
    private var filled = 0

    private val histogram = IntArray(BINS)

    /** 够响、算进平均的有多少秒。 */
    var seconds: Float = 0f
        private set

    /** 到现在为止的响度，还没有够响的声音时为 null。 */
    var loudness: Float? = null
        private set

    /** 换成新的格式接着量，量过的留着。 */
    fun configure(sampleRate: Int, channelCount: Int) {
        channels = channelCount
        stepFrames = max(1, sampleRate / STEPS_PER_SECOND)
        weights = DoubleArray(channelCount) { channelWeight(channelCount, it) }
        shelf = Biquad.shelf(sampleRate)
        highPass = Biquad.highPass(sampleRate)
        states = DoubleArray(channelCount * STATES)
        forgetWindow()
    }

    /** 跳转之后，前后的声音接不上：不算进同一段。 */
    fun forgetWindow() {
        states.fill(0.0)
        energy = 0.0
        frames = 0
        next = 0
        filled = 0
    }

    /** 从头量。 */
    fun clear() {
        forgetWindow()
        histogram.fill(0)
        seconds = 0f
        loudness = null
    }

    /** 量 [samples] 的前 [length] 个采样（各声道交错排列）。 */
    fun measure(samples: ShortArray, length: Int) {
        if (channels == 0) return
        val total = length / channels
        var from = 0
        while (from < total) {
            val count = min(total - from, stepFrames - frames)
            for (channel in 0 until channels) {
                val weight = weights[channel]
                if (weight > 0) energy += weight * filteredEnergy(samples, from, count, channel)
            }
            from += count
            frames += count
            if (frames == stepFrames) endStep()
        }
    }

    private fun filteredEnergy(samples: ShortArray, from: Int, count: Int, channel: Int): Double {
        val a = shelf
        val b = highPass
        val base = channel * STATES
        var a1 = states[base]
        var a2 = states[base + 1]
        var b1 = states[base + 2]
        var b2 = states[base + 3]
        var sum = 0.0
        var i = from * channels + channel
        repeat(count) {
            val x = samples[i] * TO_UNIT
            val y = a.b0 * x + a1
            a1 = a.b1 * x - a.a1 * y + a2
            a2 = a.b2 * x - a.a2 * y
            val z = b.b0 * y + b1
            b1 = b.b1 * y - b.a1 * z + b2
            b2 = b.b2 * y - b.a2 * z
            sum += z * z
            i += channels
        }
        states[base] = a1
        states[base + 1] = a2
        states[base + 2] = b1
        states[base + 3] = b2
        return sum
    }

    private fun endStep() {
        recent[next] = energy / frames
        next = (next + 1) % STEPS_PER_WINDOW
        filled = min(filled + 1, STEPS_PER_WINDOW)
        energy = 0.0
        frames = 0
        if (filled < STEPS_PER_WINDOW) return
        val level = lufs(recent.average())
        if (level < QUIETEST) return
        histogram[((level - QUIETEST) / BIN_SIZE).toInt().coerceAtMost(BINS - 1)]++
        average()
    }

    /** 比平均轻 10 LU 以上的再去掉，剩下的重新平均：说话之间的停顿、安静的场面不算。 */
    private fun average() {
        val rough = averageFrom(0) ?: return
        val gate = ((rough - RELATIVE_GATE - QUIETEST) / BIN_SIZE).toInt().coerceIn(0, BINS - 1)
        loudness = averageFrom(gate)?.toFloat()
        var counted = 0
        for (bin in gate until BINS) counted += histogram[bin]
        seconds = counted.toFloat() / STEPS_PER_SECOND
    }

    private fun averageFrom(first: Int): Double? {
        var count = 0
        var sum = 0.0
        for (bin in first until BINS) {
            val n = histogram[bin]
            if (n == 0) continue
            count += n
            sum += n * BIN_ENERGY[bin]
        }
        return if (count == 0) null else lufs(sum / count)
    }

    /** 双二阶滤波器，a0 已经归一。 */
    private class Biquad(val b0: Double, val b1: Double, val b2: Double, val a1: Double, val a2: Double) {
        companion object {
            val IDENTITY = Biquad(1.0, 0.0, 0.0, 0.0, 0.0)

            /** 头部对高频的抬升。标准只给了 48 kHz 的系数，这里从对应的模拟滤波器换算，别的采样率也准。 */
            fun shelf(sampleRate: Int): Biquad {
                val k = tan(PI * 1681.974450955533 / sampleRate)
                val q = 0.7071752369554196
                val high = 10.0.pow(3.999843853973347 / 20)
                val band = high.pow(0.4996667741545416)
                val a0 = 1 + k / q + k * k
                return Biquad(
                    b0 = (high + band * k / q + k * k) / a0,
                    b1 = 2 * (k * k - high) / a0,
                    b2 = (high - band * k / q + k * k) / a0,
                    a1 = 2 * (k * k - 1) / a0,
                    a2 = (1 - k / q + k * k) / a0,
                )
            }

            /** 人耳对低频不敏感。 */
            fun highPass(sampleRate: Int): Biquad {
                val k = tan(PI * 38.13547087602444 / sampleRate)
                val q = 0.5003270373238773
                val a0 = 1 + k / q + k * k
                return Biquad(b0 = 1.0, b1 = -2.0, b2 = 1.0, a1 = 2 * (k * k - 1) / a0, a2 = (1 - k / q + k * k) / a0)
            }
        }
    }

    companion object {
        private const val TO_UNIT = 1.0 / 32768
        private const val STATES = 4
        private const val STEPS_PER_SECOND = 10
        private const val STEPS_PER_WINDOW = 4
        private const val RELATIVE_GATE = 10.0

        /** 比这还轻的不算。 */
        const val QUIETEST = -50.0
        private const val BIN_SIZE = 0.1
        private const val BINS = 600
        private val BIN_ENERGY = DoubleArray(BINS) { 10.0.pow((QUIETEST + (it + 0.5) * BIN_SIZE + 0.691) / 10) }

        private fun lufs(energy: Double): Double = if (energy <= 0) -200.0 else -0.691 + 10 * log10(energy)

        /** 环绕声道听起来更响，低音声道不算。单声道会从左右两个喇叭一起出来，算两份。 */
        private fun channelWeight(channelCount: Int, channel: Int): Double {
            // Android 的声道顺序：左前、右前、中置、低音、左后、右后……没有低音的 5.0 是左前、右前、中置、左后、右后
            val firstSurround = when (channelCount) {
                1 -> return 2.0
                4 -> 2
                5 -> 3
                6, 7, 8 -> if (channel == 3) return 0.0 else 4
                else -> channelCount
            }
            return if (channel >= firstSurround) 1.41 else 1.0
        }
    }
}
