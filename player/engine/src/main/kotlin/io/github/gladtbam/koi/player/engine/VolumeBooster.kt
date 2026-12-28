package io.github.gladtbam.koi.player.engine

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * 音量增强：整体提高几分贝，提高后会超过满幅的地方把倍数压低，不削波、不破音。
 *
 * 每 [blockFrames] 帧看一次峰值，提前一块开始压，压完慢慢放回来；块内逐帧渐变，不会有咔哒声。
 * 所有声道乘同一个倍数，声道之间的平衡不变。处理 16 位 PCM，就地修改。
 * 播放线程上用，[boostDb] 可以在别的线程上改。
 */
internal class VolumeBooster {

    @Volatile
    var boostDb: Int = 0

    /** 另外再调高（正）或调低（负）几分贝，见 [VolumeLeveler]。 */
    var levelingDb: Float = 0f

    /** 播放器的音量，1 是原样。编成 AC-3 时系统调不了音量，在编之前乘上，见 [DolbyDigitalAudioSink]。 */
    @Volatile
    var volume: Float = 1f

    private var channels = 0
    private var blockFrames = 1
    private var release = 1f

    /** 目前提高到几倍，改了档位以后渐变过去。 */
    private var boost = 1f

    /** 为了不超过上限压低到 [boost] 的几分之几，1 是没压。 */
    private var reduction = 1f

    /** 上一块结束时实际乘的倍数。 */
    private var gain = 1f

    fun configure(sampleRate: Int, channelCount: Int) {
        channels = channelCount
        blockFrames = max(1, sampleRate / BLOCKS_PER_SECOND)
        release = 1f / (RELEASE_SECONDS * BLOCKS_PER_SECOND)
        reset()
    }

    /** 跳转、换流之后不用渐变。 */
    fun reset() {
        boost = target()
        reduction = 1f
        gain = boost
    }

    /** 处理 [samples] 的前 [length] 个采样（各声道交错排列）。 */
    fun process(samples: ShortArray, length: Int) {
        if (channels == 0) return
        val target = target()
        if (target == 1f && boost == 1f && gain == 1f) return
        val block = blockFrames * channels
        var start = 0
        var allowed = allowedGain(samples, 0, min(block, length))
        while (start < length) {
            val end = min(start + block, length)
            // 下一块更响的话，在这一块里就压下来；这一次给的数据到头了，看不到下一块
            val next = if (end < length) allowedGain(samples, end, min(end + block, length)) else Float.MAX_VALUE
            boost = if (target > boost) min(target, boost * RAMP) else max(target, boost / RAMP)
            val needed = min(1f, min(allowed, next) / boost)
            reduction = min(needed, reduction + (1 - reduction) * release + RELEASE_MIN)
            val from = min(gain, allowed)
            val to = boost * reduction
            val frames = (end - start) / channels
            for (frame in 0 until frames) {
                val multiplier = from + (to - from) * (frame + 1) / frames
                for (i in start + frame * channels until start + (frame + 1) * channels) {
                    samples[i] = (samples[i] * multiplier).coerceIn(-MAX_SAMPLE, MAX_SAMPLE).toInt().toShort()
                }
            }
            gain = to
            allowed = next
            start = end
        }
    }

    private fun target(): Float = 10f.pow((boostDb + levelingDb) / 20f) * volume

    /** 这一段最多乘几倍不超过上限。 */
    private fun allowedGain(samples: ShortArray, start: Int, end: Int): Float {
        var peak = 0
        for (i in start until end) peak = max(peak, abs(samples[i].toInt()))
        return if (peak == 0) Float.MAX_VALUE else max(1f, CEILING / peak)
    }

    private companion object {
        const val MAX_SAMPLE = 32767f

        /** 提高后的峰值不超过满幅的 95%：系统混音、重采样时还会再高一点。原来就更响的不动。 */
        const val CEILING = 0.95f * MAX_SAMPLE
        const val BLOCKS_PER_SECOND = 500

        /** 压低以后放回来大约用这么久，太快会听出忽大忽小。 */
        const val RELEASE_SECONDS = 0.3f
        const val RELEASE_MIN = 1e-4f

        /** 改档位时每块（2 毫秒）最多变这么多倍，12 dB 约 0.1 秒。 */
        const val RAMP = 1.03f
    }
}

/**
 * 把 [VolumeBooster] 接进 Media3 的音频输出，放在最后：音量增强和 [VolumeLeveler] 要调的一起乘上。
 * 只处理解码出来的 PCM，直通给功放的杜比、DTS 不经过这里。
 */
internal class VolumeBoostAudioProcessor(private val leveler: VolumeLeveler) : Pcm16AudioProcessor() {
    private val booster = VolumeBooster()

    /** 已经出过声音。 */
    private var started = false

    var boostDb: Int
        get() = booster.boostDb
        set(value) {
            booster.boostDb = value
        }

    /** 见 [VolumeBooster.volume]。 */
    var volume: Float by booster::volume

    override fun supports(channelCount: Int): Boolean = true

    override fun configure(sampleRate: Int, channelCount: Int) = booster.configure(sampleRate, channelCount)

    override fun process(samples: ShortArray, length: Int) {
        booster.levelingDb = leveler.adjustDb ?: 0f
        // 按记住的响度开始时，第一下就是调好的音量，不从原来的音量渐变过去
        if (!started) booster.reset()
        started = true
        booster.process(samples, length)
    }

    override fun restart() = booster.reset()
}
