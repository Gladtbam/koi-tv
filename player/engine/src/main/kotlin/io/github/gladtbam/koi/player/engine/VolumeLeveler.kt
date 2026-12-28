package io.github.gladtbam.koi.player.engine

import kotlin.math.max
import kotlin.math.min

/**
 * 统一各片音量：边播边量响度（[LoudnessMeter]），算出要调多少分贝才到 [TARGET]。
 * 只看整部片子的平均，片子里响的、轻的一起调，强弱对比不变；调得很慢，听不出在变。
 *
 * 量得越久越准：刚开始时按上次记住的 [known]，没有时先不动，响的很快压下来，轻的多量一会儿再抬高
 * （开头多半比正片轻，抬早了正片会太响）。调整由 [VolumeBooster] 去乘，和音量增强一起压住峰值。
 *
 * 在播放线程上用；[enabled]、[known]、[startOver] 可以在别的线程上改，[gainDb]、[measured] 可以在别的线程上读。
 */
internal class VolumeLeveler {
    private val meter = LoudnessMeter()
    private var sampleRate = 0
    private var channels = 1

    @Volatile
    var enabled = false

    /** 这部片子或这部剧以前量到的响度，没量过为 null。 */
    @Volatile
    var known: Float? = null

    @Volatile
    private var startOver = false

    /** 正在量；关着时不量。 */
    private var running = false

    /** 开始量之前认为有多响，[startWeight] 是它相当于量了多少秒。 */
    private var start: Float? = null
    private var startWeight = 0f

    /** 现在调高（正）或调低（负）几分贝。 */
    @Volatile
    var gainDb = 0f
        private set

    /** 量到的响度，量得还不够久、或者关着时为 null。 */
    @Volatile
    var measured: Float? = null
        private set

    /** 处理过声音：直通给功放时不经过这里，一直是 false。 */
    @Volatile
    var active = false
        private set

    fun configure(sampleRate: Int, channelCount: Int) {
        this.sampleRate = sampleRate
        channels = channelCount
        meter.configure(sampleRate, channelCount)
    }

    /** 跳转了。 */
    fun onDiscontinuity() = meter.forgetWindow()

    /** 换了音轨，或者前面的处理变了：响度可能不一样，重新量。从现在的音量开始慢慢变。 */
    fun startOver() {
        startOver = true
    }

    fun process(samples: ShortArray, length: Int) {
        if (sampleRate == 0) return
        if (!enabled) {
            if (running) stop()
            return
        }
        if (!running) {
            running = true
            begin(known, KNOWN_WEIGHT)
            gainDb = start?.let(::gainFor) ?: 0f
        } else if (startOver) {
            begin(estimate(), START_OVER_WEIGHT)
        }
        startOver = false
        active = true
        meter.measure(samples, length)
        measured = if (meter.seconds < ENOUGH_SECONDS) null else if (start == null) meter.loudness else estimate()
        val wanted = estimate()?.let(::gainFor) ?: 0f
        val elapsed = length.toFloat() / channels / sampleRate
        gainDb = if (wanted > gainDb) min(wanted, gainDb + RAISE_PER_SECOND * elapsed) else max(wanted, gainDb - LOWER_PER_SECOND * elapsed)
    }

    private fun begin(loudness: Float?, weight: Float) {
        meter.clear()
        start = loudness
        startWeight = weight
    }

    private fun stop() {
        running = false
        active = false
        gainDb = 0f
        measured = null
    }

    /** 开始时的估计和量到的按各自的时长平均。 */
    private fun estimate(): Float? {
        val loudness = meter.loudness ?: return start
        val before = start ?: TARGET
        val weight = if (start != null) startWeight else if (loudness > TARGET) LOUD_WEIGHT else QUIET_WEIGHT
        return (before * weight + loudness * meter.seconds) / (weight + meter.seconds)
    }

    private fun gainFor(loudness: Float): Float = (TARGET - loudness).coerceIn(-MAX_LOWER, MAX_RAISE)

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
        private const val START_OVER_WEIGHT = 20f
        private const val LOUD_WEIGHT = 8f
        private const val QUIET_WEIGHT = 45f

        /** 量满这么久才值得记下来。 */
        private const val ENOUGH_SECONDS = 120f
    }
}
