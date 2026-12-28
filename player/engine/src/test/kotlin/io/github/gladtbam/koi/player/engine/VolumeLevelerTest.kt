package io.github.gladtbam.koi.player.engine

import kotlin.math.abs
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VolumeLevelerTest {

    private fun leveler(known: Float? = null) = VolumeLeveler().apply {
        enabled = true
        this.known = known
        configure(RATE, 2)
    }

    private fun stereo(seconds: Float, db: Float) = tone(seconds, listOf(db, db), RATE)

    private fun VolumeLeveler.feed(samples: ShortArray) = samples.inChunks(2, CHUNK) { process(it, it.size) }

    /** 一遍一遍喂同一分钟的声音，不用把几十分钟都放进内存。 */
    private fun VolumeLeveler.feed(minutes: Int, db: Float) {
        val minute = stereo(60f, db)
        repeat(minutes) { feed(minute) }
    }

    @Test
    fun `关着时不量也不调`() {
        val leveler = leveler().apply { enabled = false }
        leveler.feed(stereo(10f, -10f))
        assertEquals(0f, leveler.gainDb)
        assertFalse(leveler.active)
        assertNull(leveler.measured)
    }

    @Test
    fun `响的片子很快压下来，轻的慢慢抬高，最后一样响`() {
        val loud = leveler()
        loud.feed(stereo(10f, -13f))
        assertTrue("${loud.gainDb}", loud.gainDb < -4f)
        loud.feed(10, -13f)
        assertEquals(-10f, loud.gainDb, 0.3f)

        val quiet = leveler()
        quiet.feed(stereo(10f, -29f))
        assertTrue("${quiet.gainDb}", quiet.gainDb in 0f..1.5f)
        quiet.feed(20, -29f)
        assertEquals(6f, quiet.gainDb, 0.3f)
    }

    @Test
    fun `调整有上限`() {
        val quiet = leveler(known = -45f)
        quiet.feed(stereo(1f, -45f))
        assertEquals(VolumeLeveler.MAX_RAISE, quiet.gainDb, 0.01f)
        val loud = leveler(known = -3f)
        loud.feed(stereo(1f, -3f))
        assertEquals(-VolumeLeveler.MAX_LOWER, loud.gainDb, 0.01f)
    }

    @Test
    fun `知道有多响时，一开始就调好`() {
        val leveler = leveler(known = -17f)
        leveler.feed(stereo(0.05f, -17f))
        assertEquals(-6f, leveler.gainDb, 0.05f)
    }

    @Test
    fun `片子里一段安静的场面不会被抬高`() {
        val leveler = leveler()
        leveler.feed(10, -20f)
        val before = leveler.gainDb
        // 安静的对话、环境声各五分钟
        leveler.feed(5, -34f)
        leveler.feed(5, -48f)
        assertEquals(before, leveler.gainDb, 0.2f)
    }

    @Test
    fun `每一步都变得很慢`() {
        val leveler = leveler()
        var last = 0f
        (stereo(5f, -29f) + stereo(30f, -8f) + stereo(30f, -29f)).inChunks(2, CHUNK) {
            leveler.process(it, it.size)
            // 一次 20 毫秒
            assertTrue(abs(leveler.gainDb - last) < 0.025f)
            last = leveler.gainDb
        }
    }

    @Test
    fun `量够两分钟才给出结果，和以前的合起来`() {
        val first = leveler()
        first.feed(1, -18f)
        assertNull(first.measured)
        first.feed(2, -18f)
        assertEquals(-18f, first.measured!!, 0.1f)

        val next = leveler(known = -18f)
        next.feed(5, -20f)
        assertEquals(-19f, next.measured!!, 0.1f)
    }

    @Test
    fun `换了音轨后按新的重新量，从现在的音量开始变`() {
        val leveler = leveler()
        leveler.feed(20, -13f)
        val before = leveler.gainDb
        leveler.startOver()
        leveler.feed(stereo(0.1f, -23f))
        assertEquals(before, leveler.gainDb, 0.05f)
        leveler.feed(10, -23f)
        assertEquals(0f, leveler.gainDb, 0.5f)
    }

    @Test
    fun `播放中关掉马上恢复原来的音量，再打开重新量`() {
        val leveler = leveler()
        leveler.feed(3, -13f)
        assertNotNull(leveler.measured)
        leveler.enabled = false
        leveler.feed(stereo(0.1f, -13f))
        assertEquals(0f, leveler.gainDb)
        assertNull(leveler.measured)
        leveler.enabled = true
        leveler.feed(stereo(10f, -13f))
        assertTrue(leveler.gainDb < -4f)
    }

    @Test
    fun `跳转、换格式后量过的还算`() {
        val leveler = leveler()
        leveler.feed(5, -13f)
        val before = leveler.gainDb
        leveler.onDiscontinuity()
        leveler.configure(RATE, 1)
        leveler.process(tone(1f, listOf(-13f), RATE), RATE)
        assertEquals(before, leveler.gainDb, 0.3f)
    }

    @Test
    fun `接进处理链后按响度调，峰值不超过上限`() {
        val effects = AudioEffects().apply {
            volumeLeveling = true
            knownLoudness = -32f
        }
        val samples = tone(2f, listOf(-32f, -32f)) + tone(2f, listOf(-3f, -3f))
        val output = play(effects, samples)
        assertEquals(9f, effects.leveledDb!!, 1f)
        assertEquals(level(samples, 0.1f, 0.4f) + 9f, level(output, 0.1f, 0.4f), 0.2f)
        assertTrue(output.maxOf { abs(it.toInt()) } <= 32767)
        assertTrue(level(output, 0.7f, 0.9f) < -0.4f)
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
