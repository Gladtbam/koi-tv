package io.github.gladtbam.koi.player.engine

import io.github.gladtbam.koi.core.model.Loudness
import io.github.gladtbam.koi.core.model.StereoSide
import kotlin.math.abs
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VolumeLevelerTest {

    private fun leveler(known: Loudness? = null) = VolumeLeveler().apply {
        enabled = true
        this.known = known
    }

    private fun stereo(seconds: Float, db: Float) = tone(seconds, listOf(db, db), RATE)

    private fun VolumeLeveler.feed(samples: ShortArray, channels: Int = 2, foldLossDb: Float = 0f) =
        samples.inChunks(channels, CHUNK) { measure(it, it.size, RATE, channels, foldLossDb) }

    /** 一遍一遍喂同一分钟的声音，不用把几十分钟都放进内存。 */
    private fun VolumeLeveler.feed(minutes: Int, db: Float) {
        val minute = stereo(60f, db)
        repeat(minutes) { feed(minute) }
    }

    private val VolumeLeveler.gain: Float get() = adjustDb!!

    @Test
    fun `关着时不量也不调`() {
        val leveler = leveler().apply { enabled = false }
        leveler.feed(stereo(10f, -10f))
        assertNull(leveler.adjustDb)
        assertNull(leveler.current)
    }

    @Test
    fun `响的片子很快压下来，轻的慢慢抬高，最后一样响`() {
        val loud = leveler()
        loud.feed(stereo(20f, -13f))
        assertTrue("${loud.gain}", loud.gain < -4f)
        loud.feed(10, -13f)
        assertEquals(-10f, loud.gain, 0.5f)

        val quiet = leveler()
        quiet.feed(stereo(10f, -29f))
        assertTrue("${quiet.gain}", quiet.gain in 0f..1.5f)
        quiet.feed(20, -29f)
        assertEquals(6f, quiet.gain, 0.3f)
    }

    @Test
    fun `片头很响时，后面的对白不会被压得太低`() {
        val leveler = leveler()
        leveler.feed(stereo(15f, -14f))
        leveler.feed(1, -27f)
        assertTrue("${leveler.gain}", leveler.gain > -2.5f)

        val extreme = leveler()
        extreme.feed(stereo(15f, -5f))
        assertEquals(-VolumeLeveler.EARLY_LOWER, extreme.gain, 0.01f)
    }

    @Test
    fun `调整有上限`() {
        val quiet = leveler(known = Loudness(-45f, 600f))
        quiet.feed(stereo(1f, -45f))
        assertEquals(VolumeLeveler.MAX_RAISE, quiet.gain, 0.01f)
        val loud = leveler(known = Loudness(-3f, 600f))
        loud.feed(stereo(1f, -3f))
        assertEquals(-VolumeLeveler.MAX_LOWER, loud.gain, 0.01f)
    }

    @Test
    fun `知道有多响时，一开始就调好`() {
        val leveler = leveler(known = Loudness(-17f, 600f))
        leveler.feed(stereo(0.05f, -17f))
        assertEquals(-6f, leveler.gain, 0.05f)
    }

    @Test
    fun `以前量得越久越可信`() {
        val sure = leveler(known = Loudness(-17f, 3000f)).also { it.feed(1, -29f) }
        val unsure = leveler(known = Loudness(-17f, 3000f).unsure()).also { it.feed(1, -29f) }
        assertTrue("${sure.gain}", sure.gain in -6f..-3.5f)
        assertTrue("${unsure.gain}", unsure.gain > 2f)
    }

    @Test
    fun `混少声道会轻多少就补回多少`() {
        val leveler = leveler(known = Loudness(-20f, 600f))
        leveler.feed(stereo(0.1f, -20f), foldLossDb = 6f)
        assertEquals(3f, leveler.gain, 0.05f)
    }

    @Test
    fun `片子里一段安静的场面不会被抬高`() {
        val leveler = leveler()
        leveler.feed(10, -20f)
        val before = leveler.gain
        // 安静的对话、环境声各五分钟
        leveler.feed(5, -34f)
        leveler.feed(5, -48f)
        assertEquals(before, leveler.gain, 0.2f)
    }

    @Test
    fun `每一步都变得很慢`() {
        val leveler = leveler()
        var last = 0f
        (stereo(5f, -29f) + stereo(30f, -8f) + stereo(30f, -29f)).inChunks(2, CHUNK) {
            leveler.measure(it, it.size, RATE, 2, 0f)
            // 一次 20 毫秒
            assertTrue(abs(leveler.gain - last) < 0.025f)
            last = leveler.gain
        }
    }

    @Test
    fun `换了播放器接着前面的调`() {
        val first = leveler().also { it.feed(1, -13f) }
        val next = leveler(known = first.current)
        next.feed(stereo(0.1f, -13f))
        assertEquals(first.gain, next.gain, 0.2f)
        assertEquals(first.current!!.seconds, next.current!!.seconds, 0.5f)
    }

    @Test
    fun `很响的片子改由服务器转码、换音轨时，音量不会突然变大`() {
        val first = leveler().also { it.feed(5, -12f) }
        assertTrue("${first.gain}", first.gain < -9f)
        val transcoded = leveler(known = first.current!!.unsure())
        transcoded.feed(stereo(0.1f, -12f))
        assertEquals(first.gain, transcoded.gain, 0.2f)
        transcoded.feed(1, -12f)
        assertEquals(first.gain, transcoded.gain, 1f)

        first.startOver()
        first.feed(1, -12f)
        assertEquals(transcoded.gain, first.gain, 1f)
    }

    @Test
    fun `刚开始就换了音轨，以前记住的照样算`() {
        val leveler = leveler(known = Loudness(-17f, 300f))
        leveler.feed(stereo(0.5f, -17f))
        leveler.startOver()
        leveler.feed(1, -29f)
        assertTrue("${leveler.gain}", leveler.gain < -3f)
    }

    @Test
    fun `换了音轨后按新的重新量，从现在的音量开始变`() {
        val leveler = leveler()
        leveler.feed(20, -13f)
        val before = leveler.gain
        leveler.startOver()
        leveler.feed(stereo(0.1f, -23f))
        assertEquals(before, leveler.gain, 0.05f)
        leveler.feed(10, -23f)
        assertEquals(0f, leveler.gain, 0.5f)
    }

    @Test
    fun `播放中关掉马上恢复原来的音量，再打开时接着前面量的`() {
        val leveler = leveler()
        leveler.feed(3, -13f)
        val before = leveler.gain
        leveler.enabled = false
        leveler.feed(stereo(0.1f, -13f))
        assertNull(leveler.adjustDb)
        leveler.enabled = true
        leveler.feed(stereo(0.1f, -13f))
        assertEquals(before, leveler.gain, 0.2f)
    }

    @Test
    fun `跳转、换格式后量过的还算`() {
        val leveler = leveler()
        leveler.feed(5, -13f)
        val before = leveler.gain
        leveler.onDiscontinuity()
        leveler.feed(tone(1f, listOf(-13f), RATE), channels = 1)
        assertEquals(before, leveler.gain, 0.3f)
    }

    @Test
    fun `接进处理链后按响度调，峰值不超过上限`() {
        val effects = AudioEffects().apply {
            volumeLeveling = true
            knownLoudness = Loudness(-32f, 600f)
        }
        val samples = tone(2f, listOf(-32f, -32f)) + tone(2f, listOf(-3f, -3f))
        val output = play(effects, samples)
        assertEquals(9f, effects.leveledDb!!, 1f)
        assertEquals(level(samples, 0.1f, 0.4f) + 9f, level(output, 0.1f, 0.4f), 0.2f)
        assertTrue(output.maxOf { abs(it.toInt()) } <= 32767)
        assertTrue(level(output, 0.7f, 0.9f) < -0.4f)
    }

    @Test
    fun `夜间模式、只听一边不影响量到的响度`() {
        fun measured(change: AudioEffects.() -> Unit): Float {
            val effects = AudioEffects().apply { volumeLeveling = true }.apply(change)
            play(effects, tone(3f, listOf(-20f, -30f)))
            return effects.measuredLoudness!!.lufs
        }
        val plain = measured {}
        assertEquals(plain, measured { nightMode = true }, 0.01f)
        assertEquals(plain, measured { stereoSide = StereoSide.RIGHT }, 0.01f)
    }

    @Test
    fun `没打开时处理链原样输出`() {
        val effects = AudioEffects()
        val samples = tone(1f, listOf(-10f, -10f))
        assertArrayEquals(samples, play(effects, samples))
        assertNull(effects.leveledDb)
        assertNull(effects.measuredLoudness)
    }

    @Test
    fun `只有多声道混成立体声才会变轻，Android 12L 起系统混的不会`() {
        fun loss(channels: Int, maxChannels: Int? = null, sdk: Int = 31, output: Int = 2) =
            foldLossDb(channels, maxChannels, sdk) { output }
        assertEquals(6f, loss(6), 0.1f)
        assertEquals(0f, loss(2))
        assertEquals(0f, loss(6, output = 6))
        assertEquals(0f, loss(6, sdk = 32))
        assertEquals(6f, loss(6, maxChannels = 2, sdk = 34), 0.1f)
        assertEquals(6f, loss(8, maxChannels = 6), 0.1f)
        assertEquals(0f, loss(8, maxChannels = 6, output = 6))
    }

    @Test
    fun `换了音轨才重新量，刚开始选上的和重复报告的不算`() {
        var changes = 0
        val watch = AudioTrackChanges { changes++ }
        watch.onSelected(null)
        watch.onSelected("1")
        watch.onSelected("1")
        watch.onSelected(null)
        watch.onSelected("1")
        assertEquals(0, changes)
        watch.onSelected("2")
        assertEquals(1, changes)
    }

    private companion object {
        /** 要喂几十分钟的声音，用低的采样率快一些。 */
        const val RATE = 8_000
        const val CHUNK = RATE / 50
    }
}
