package io.github.gladtbam.koi.player.engine

import android.os.Build
import io.github.gladtbam.koi.core.model.Loudness
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max
import kotlin.math.min

/**
 * 统一各片音量：边播边量响度（[LoudnessMeter]），算出要调多少分贝才到 [TARGET]。
 * 只看整部片子的平均，片子里响的、轻的一起调，强弱对比不变；调得很慢，听不出在变。
 *
 * 量得越久越准：刚开始时按上次记住的 [known]，没有时先不动，响的较快压下来，轻的多量一会儿再抬高
 * （开头多半比正片轻，抬早了正片会太响）。开头也可能是很响的片头，还说不准时最多压 [EARLY_LOWER]。
 *
 * 量的是片源本来的声音，在各种处理之前（[LoudnessAudioProcessor]），记下的响度和开没开夜间模式、对白增强无关；
 * 调整在最后由 [VolumeBooster] 去乘，和音量增强一起压住峰值。
 *
 * 在播放线程上用；[enabled]、[known]、[startOver] 可以在别的线程上改，[current]、[adjustDb] 可以在别的线程上读。
 */
internal class VolumeLeveler {
    private val meter = LoudnessMeter()
    private var sampleRate = 0
    private var channels = 0

    @Volatile
    var enabled = false

    /** 这部片子或这部剧以前量到的响度，没量过为 null。开始量之前设。 */
    @Volatile
    var known: Loudness? = null

    private val startOver = AtomicBoolean()

    /** 开始量过。关掉再打开时接着量，前面量的还算。 */
    private var begun = false
    private var running = false

    /** 开始量之前认为有多响，[startWeight] 是它相当于量了多少秒。 */
    private var start: Float? = null
    private var startWeight = 0f

    /** 开始时的估计已经可信，见 [Loudness.settled]。 */
    private var startSettled = false

    private var gainDb = 0f

    /** 到现在为止认为有多响，还不知道时为 null。 */
    @Volatile
    var current: Loudness? = null
        private set

    /** 现在一共调高（正）或调低（负）几分贝；没有起作用（关着、直通给功放）时为 null。 */
    @Volatile
    var adjustDb: Float? = null
        private set

    /** 跳转了。 */
    fun onDiscontinuity() = meter.forgetWindow()

    /** 换了音轨：响度可能不一样，重新量。从现在的音量开始慢慢变。 */
    fun startOver() = startOver.set(true)

    /** 声音不再经过这里。 */
    fun idle() {
        adjustDb = null
    }

    /** 量 [samples] 的前 [length] 个采样。[foldLossDb] 是后面混少声道时会轻多少分贝，要补回来。 */
    fun measure(samples: ShortArray, length: Int, sampleRate: Int, channels: Int, foldLossDb: Float) {
        if (!enabled) {
            running = false
            return idle()
        }
        if (sampleRate != this.sampleRate || channels != this.channels) {
            this.sampleRate = sampleRate
            this.channels = channels
            meter.configure(sampleRate, channels)
        }
        if (!begun) {
            begun = true
            known?.let { begin(it.lufs, min(it.seconds, KNOWN_WEIGHT), it.settled) }
        }
        if (startOver.getAndSet(false)) {
            // 刚开始播放时先选上默认的音轨，再换成要听的：还没量到什么，以前记住的照样算
            if (meter.seconds < STARTED_SECONDS) {
                begin(start, startWeight, startSettled)
            } else {
                begin(
                    estimate(),
                    Loudness.UNSURE_SECONDS,
                    isSettled(),
                )
            }
        }
        meter.measure(samples, length)
        val wanted = wantedDb()
        val elapsed = length.toFloat() / channels / sampleRate
        gainDb = when {
            // 刚开始或者刚打开：知道有多响时马上调好
            !running -> if (start != null || meter.seconds >= STARTED_SECONDS) wanted else 0f
            wanted > gainDb -> min(wanted, gainDb + RAISE_PER_SECOND * elapsed)
            else -> max(wanted, gainDb - LOWER_PER_SECOND * elapsed)
        }
        running = true
        adjustDb = gainDb + foldLossDb
        current = estimate()?.let { Loudness(it, weight() + meter.seconds, isSettled()) }
    }

    private fun begin(loudness: Float?, weight: Float, settled: Boolean) {
        meter.clear()
        start = loudness
        startWeight = weight
        startSettled = settled
    }

    private fun isSettled(): Boolean = startSettled || weight() + meter.seconds >= Loudness.SETTLED_SECONDS

    /** 开始时的估计和量到的按各自的时长平均。 */
    private fun estimate(): Float? {
        val loudness = meter.loudness ?: return start
        val weight = weight()
        return ((start ?: TARGET) * weight + loudness * meter.seconds) / (weight + meter.seconds)
    }

    private fun weight(): Float = when {
        start != null -> startWeight
        (meter.loudness ?: TARGET) > TARGET -> LOUD_WEIGHT
        else -> QUIET_WEIGHT
    }

    private fun wantedDb(): Float {
        val loudness = estimate() ?: return 0f
        val lowest = if (isSettled()) MAX_LOWER else EARLY_LOWER
        return (TARGET - loudness).coerceIn(-lowest, MAX_RAISE)
    }

    companion object {
        /** 欧洲广播用的标准（EBU R 128）。再响的话，动态大的电影抬高后峰值会压掉太多。 */
        const val TARGET = -23f
        const val MAX_RAISE = 9f
        const val MAX_LOWER = 12f

        /** 抬高要慢，听不出来；压低快一些，免得太响。 */
        private const val RAISE_PER_SECOND = 0.3f
        private const val LOWER_PER_SECOND = 1f

        // 开始时的估计相当于量了多少秒
        private const val KNOWN_WEIGHT = 300f
        private const val LOUD_WEIGHT = 20f
        private const val QUIET_WEIGHT = 45f

        /** 连同开始时的估计还没有 [Loudness.SETTLED_SECONDS] 时，最多压低这么多。 */
        const val EARLY_LOWER = 6f

        /** 量了不到这么久，当作还没开始。 */
        private const val STARTED_SECONDS = 5f
    }
}

/** 处理链的第一个：把片源本来的声音交给 [leveler] 量，声音不变。 */
internal class LoudnessAudioProcessor(
    private val leveler: VolumeLeveler,
    private val foldLoss: (channels: Int) -> Float,
) : Pcm16AudioProcessor() {
    private var sampleRate = 0
    private var channels = 0

    /** 每次跳转、换输出设备后重新问，用到时才问。 */
    private var foldLossDb: Float? = null

    override fun supports(channelCount: Int): Boolean = true

    override fun configure(sampleRate: Int, channelCount: Int) {
        this.sampleRate = sampleRate
        channels = channelCount
        restart()
    }

    override fun process(samples: ShortArray, length: Int) {
        val loss = if (leveler.enabled) foldLossDb ?: foldLoss(channels).also { foldLossDb = it } else 0f
        leveler.measure(samples, length, sampleRate, channels, loss)
    }

    override fun restart() {
        foldLossDb = null
        leveler.onDiscontinuity()
    }

    override fun onReset() {
        super.onReset()
        leveler.idle()
    }
}

/**
 * 声音有 [channels] 个声道，输出时混成立体声会轻多少分贝：叠在一起怕超过满幅，整体减了半。
 *
 * Koi 自己混（[maxChannels] 是 2，见 [ChannelDownmixer]）时总是这样；系统混时 Android 12 及以前也减半，12L 起不减
 * （见 AOSP audio_utils 的 ChannelMix.h）。[outputChannels] 是设备能输出几个声道，要问系统，用到时才问。
 */
internal fun foldLossDb(channels: Int, maxChannels: Int?, sdk: Int, outputChannels: () -> Int): Float = when {
    channels <= STEREO -> 0f
    maxChannels == STEREO -> HALF_DB
    sdk < Build.VERSION_CODES.S_V2 && outputChannels() == STEREO -> HALF_DB
    else -> 0f
}

private const val STEREO = 2
private const val HALF_DB = 6.02f
