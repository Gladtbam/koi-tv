package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.model.SoundOutputKind
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SoundLossRulesTest {
    private var output = SoundOutputKind.BLUETOOTH
    private val lost = mutableListOf<SoundLoss>()

    private fun TestScope.rules() = SoundLossRules(this, { output }, lost::add)

    @Test
    fun `耳机断开时马上停`() = runTest {
        rules().onBecomingNoisy()
        assertEquals(listOf(SoundLoss.HEADPHONES), lost)
    }

    @Test
    fun `HDMI 断开一会儿还没连上才算关了电视`() = runTest {
        output = SoundOutputKind.HDMI
        val rules = rules()
        rules.onHdmi(plugged = true)
        // 两种广播都会来，只停一次
        rules.onBecomingNoisy()
        rules.onHdmi(plugged = false)
        advanceTimeBy(SoundLossRules.HDMI_GRACE_MS)
        assertEquals(emptyList<SoundLoss>(), lost)
        advanceTimeBy(1)
        assertEquals(listOf(SoundLoss.SCREEN), lost)
    }

    @Test
    fun `换刷新率时 HDMI 断一下又连上，不停`() = runTest {
        output = SoundOutputKind.HDMI
        val rules = rules()
        rules.onHdmi(plugged = true)
        rules.onHdmi(plugged = false)
        advanceTimeBy(3_000)
        rules.onHdmi(plugged = true)
        advanceTimeBy(60_000)
        assertEquals(emptyList<SoundLoss>(), lost)
    }

    @Test
    fun `用蓝牙听的时候关电视也停`() = runTest {
        val rules = rules()
        rules.onHdmi(plugged = true)
        rules.onHdmi(plugged = false)
        advanceTimeBy(SoundLossRules.HDMI_GRACE_MS + 1)
        assertEquals(listOf(SoundLoss.SCREEN), lost)
    }

    @Test
    fun `一开始就没接 HDMI 的电视机不停`() = runTest {
        output = SoundOutputKind.SPEAKER
        rules().onHdmi(plugged = false)
        advanceTimeBy(60_000)
        assertEquals(emptyList<SoundLoss>(), lost)
    }

    @Test
    fun `离开播放页后不再等`() = runTest {
        val rules = rules()
        rules.onHdmi(plugged = true)
        rules.onHdmi(plugged = false)
        rules.forget()
        advanceTimeBy(60_000)
        assertEquals(emptyList<SoundLoss>(), lost)
    }

    @Test
    fun `离开播放页期间断开的 HDMI 回来后不算`() = runTest {
        val rules = rules()
        rules.onHdmi(plugged = true)
        rules.forget()
        rules.onHdmi(plugged = false)
        advanceTimeBy(60_000)
        assertEquals(emptyList<SoundLoss>(), lost)
    }

    @Test
    fun `还没出过声时换刷新率，不当成耳机断开`() = runTest {
        output = SoundOutputKind.OTHER
        val rules = rules()
        rules.onHdmi(plugged = true)
        rules.onBecomingNoisy()
        rules.onHdmi(plugged = false)
        rules.onBecomingNoisy()
        advanceTimeBy(3_000)
        rules.onHdmi(plugged = true)
        advanceTimeBy(60_000)
        assertEquals(emptyList<SoundLoss>(), lost)
    }

    @Test
    fun `没接 HDMI 也不知道从哪里出声时，按耳机断开算`() = runTest {
        output = SoundOutputKind.OTHER
        rules().onBecomingNoisy()
        assertEquals(listOf(SoundLoss.HEADPHONES), lost)
    }
}
