package io.github.gladtbam.koi.player.engine

import io.github.gladtbam.koi.core.model.SoundPrint
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 给声音算指纹：每 [SoundPrint.FRAME_MS] 毫秒一个 32 位的数，同一段音乐在不同集里算出来的几乎一样，
 * 音量、压缩方式不同也不要紧。用来认出每集都有的片头、片尾，见 [EpisodeSound]。
 *
 * 做法和常见的音频指纹一样（Haitsma、Kalker，2002）：300 到 2000 Hz 按音高分成 33 段，看相邻两段的能量差
 * 比 [SPAN] 帧以前变大还是变小，每个比较是一位。每秒 16 次 2048 点的变换，弱盒子上也只占百分之一左右的处理器。
 * [EpisodeSound] 不要的帧不算。
 *
 * 帧落在片子时间的固定格子上，从哪里开始播、怎么跳转，同一处的帧号都一样。
 */
internal class SoundPrinter {
    /** 算给谁听；为 null 时不算。 */
    var listener: EpisodeSound? = null

    /** 几个采样平均成一个，降到 6 kHz 左右。 */
    private var step = 1
    private var channels = 1
    private var rate = 6_000.0

    /** 各段的边界，是变换结果里的第几个。 */
    private val edges = IntArray(BANDS + 1)

    private val ring = FloatArray(WINDOW)

    /** 降采样后，下一个采样在片子里是第几个；还不知道播到哪里时是 -1。 */
    private var next = -1L

    /** 还有几个采样在片子开头之前，不要：开头先送静音时从负的位置开始。 */
    private var early = 0L
    private var frame = 0

    /** [frame] 的窗口到第几个采样为止。 */
    private var frameEnd = 0L
    private var sum = 0
    private var summed = 0

    private val real = DoubleArray(WINDOW)
    private val imaginary = DoubleArray(WINDOW)

    /** 前 [SPAN] 帧各段的能量；[history] 是连着算了几帧。 */
    private val energies = Array(SPAN) { DoubleArray(BANDS) }
    private var history = 0

    fun configure(sampleRate: Int, channelCount: Int) {
        channels = channelCount
        step = max(1, (sampleRate / RATE).roundToInt())
        rate = sampleRate.toDouble() / step
        for (band in 0..BANDS) {
            edges[band] =
                (LOWEST_HZ * (HIGHEST_HZ / LOWEST_HZ).pow(band.toDouble() / BANDS) * WINDOW / rate).roundToInt()
        }
        next = -1
    }

    /** 从片子的 [positionUs] 这里重新开始听，可以在开头之前。 */
    fun moveTo(positionUs: Long) {
        val position = (positionUs * rate / 1_000_000).toLong()
        next = max(0L, position)
        early = max(0L, -position)
        history = 0
        sum = 0
        summed = 0
        // 第一个整个窗口都听得到的帧
        frame = SoundPrint.frameAt(positionUs.coerceAtLeast(0) / 1_000)
        while (startOf(frame) < next) frame++
        frameEnd = startOf(frame) + WINDOW
    }

    /** 接着听 [samples] 的前 [length] 个采样，各声道交错排列。 */
    fun add(samples: ShortArray, length: Int) {
        if (next < 0) return
        var index = 0
        while (index + channels <= length) {
            for (channel in 0 until channels) sum += samples[index + channel]
            index += channels
            if (++summed < step) continue
            val sample = sum.toFloat() / (step * channels)
            sum = 0
            summed = 0
            if (early > 0) {
                early--
                continue
            }
            ring[(next % WINDOW).toInt()] = sample
            next++
            if (next == frameEnd) finishFrame()
        }
    }

    private fun startOf(frame: Int): Long = floor(frame * rate * SoundPrint.FRAME_MS / 1_000).toLong()

    private fun finishFrame() {
        val listener = listener
        if (listener?.wants(frame) == true) {
            val before = energies[frame % SPAN]
            val power = measure()
            val print = if (history < SPAN || power < QUIET * QUIET) SoundPrint.UNKNOWN else compare(before)
            bands.copyInto(before)
            history++
            listener.hear(frame, print)
        } else {
            history = 0
        }
        frame++
        frameEnd = startOf(frame) + WINDOW
    }

    private val bands = DoubleArray(BANDS)

    /** 算出这个窗口各段的能量，放进 [bands]；返回声音的平均能量。 */
    private fun measure(): Double {
        var power = 0.0
        val start = next % WINDOW
        for (index in 0 until WINDOW) {
            val sample = ring[((start + index) % WINDOW).toInt()].toDouble()
            power += sample * sample
            real[index] = sample * HANN[index]
            imaginary[index] = 0.0
        }
        transform(real, imaginary)
        for (band in 0 until BANDS) {
            var energy = 0.0
            for (index in edges[band] until max(edges[band + 1], edges[band] + 1)) {
                energy += real[index] * real[index] + imaginary[index] * imaginary[index]
            }
            bands[band] = energy
        }
        return power / WINDOW
    }

    private fun compare(before: DoubleArray): Int {
        var print = 0
        for (bit in 0 until BANDS - 1) {
            if (bands[bit] - bands[bit + 1] > before[bit] - before[bit + 1]) print = print or (1 shl bit)
        }
        // 碰巧全是 0 时不能当作没听到
        return if (print == SoundPrint.UNKNOWN) 1 else print
    }

    private companion object {
        const val RATE = 6_000f
        const val WINDOW = 2_048
        const val BANDS = 33
        const val LOWEST_HZ = 300.0
        const val HIGHEST_HZ = 2_000.0

        /** 和几帧以前比，合 125 毫秒。 */
        const val SPAN = 2

        /** 比这还轻（约 -64 dBFS）当作没有声音：两段静音比起来会完全一样。 */
        const val QUIET = 20.0

        val HANN = DoubleArray(WINDOW) { 0.5 - 0.5 * cos(2 * PI * it / (WINDOW - 1)) }
        val COS = DoubleArray(WINDOW / 2) { cos(2 * PI * it / WINDOW) }
        val SIN = DoubleArray(WINDOW / 2) { -sin(2 * PI * it / WINDOW) }

        /** 就地做快速傅里叶变换，长度是 [WINDOW]。 */
        fun transform(real: DoubleArray, imaginary: DoubleArray) {
            var swap = 0
            for (index in 1 until WINDOW) {
                var bit = WINDOW shr 1
                while (swap and bit != 0) {
                    swap = swap xor bit
                    bit = bit shr 1
                }
                swap = swap xor bit
                if (index < swap) {
                    real[index] = real[swap].also { real[swap] = real[index] }
                    imaginary[index] = imaginary[swap].also { imaginary[swap] = imaginary[index] }
                }
            }
            var size = 2
            while (size <= WINDOW) {
                val half = size / 2
                val stride = WINDOW / size
                for (start in 0 until WINDOW step size) {
                    for (index in 0 until half) {
                        val upper = start + index
                        val lower = upper + half
                        val c = COS[index * stride]
                        val s = SIN[index * stride]
                        val re = real[lower] * c - imaginary[lower] * s
                        val im = real[lower] * s + imaginary[lower] * c
                        real[lower] = real[upper] - re
                        imaginary[lower] = imaginary[upper] - im
                        real[upper] += re
                        imaginary[upper] += im
                    }
                }
                size *= 2
            }
        }
    }
}
