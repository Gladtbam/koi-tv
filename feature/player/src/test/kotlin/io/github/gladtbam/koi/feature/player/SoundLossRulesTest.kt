package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.model.SoundOutput
import io.github.gladtbam.koi.core.model.SoundOutputKind
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SoundLossRulesTest {
    private val headphones = SoundOutput(SoundOutputKind.BLUETOOTH, "WH-1000XM5")
    private val lost = mutableListOf<SoundLoss>()

    /** 还接着别的耳机、音箱。 */
    private var others = false
    private var chosen: SoundOutput? = null

    private fun TestScope.rules(output: SoundOutput = headphones) = SoundLossRules(this, lost::add, hasPersonal = {
        others
    }, chosen = { chosen }) { currentTime }.apply { onOutput(output) }

    private fun TestScope.settle() = advanceTimeBy(SoundLossRules.SWITCH_GRACE_MS + 1)

    @Test
    fun `耳机断开时马上停`() = runTest {
        rules().onBecomingNoisy()
        assertEquals(listOf(SoundLoss.HEADPHONES), lost)
    }

    @Test
    fun `HDMI 断开一会儿还没连上才算关了电视`() = runTest {
        val rules = rules(SoundOutput(SoundOutputKind.HDMI))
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
        val rules = rules(SoundOutput(SoundOutputKind.HDMI))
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
    fun `选了从喇叭或 HDMI 出声时，接着的耳机断开了不停`() = runTest {
        listOf(SoundOutputKind.SPEAKER, SoundOutputKind.HDMI).forEach { kind ->
            val rules = rules()
            rules.onHdmi(plugged = true)
            chosen = SoundOutput(kind).also(rules::onOutput)
            advanceTimeBy(60_000)
            rules.onBecomingNoisy()
            rules.onRemoved(headphones)
            advanceTimeBy(60_000)
            assertEquals("$kind", emptyList<SoundLoss>(), lost)
        }
    }

    @Test
    fun `没选过、选的正是断开的耳机时照停，哪怕以为声音从喇叭出`() = runTest {
        rules(SoundOutput(SoundOutputKind.SPEAKER)).run {
            advanceTimeBy(60_000)
            onBecomingNoisy()
        }
        chosen = headphones
        rules().onBecomingNoisy()
        assertEquals(listOf(SoundLoss.HEADPHONES, SoundLoss.HEADPHONES), lost)
    }

    @Test
    fun `选了从 HDMI 出声，HDMI 断开了照停`() = runTest {
        val hdmi = SoundOutput(SoundOutputKind.HDMI)
        chosen = hdmi
        val rules = rules(hdmi)
        rules.onHdmi(plugged = true)
        rules.onBecomingNoisy()
        rules.onHdmi(plugged = false)
        advanceTimeBy(SoundLossRules.HDMI_GRACE_MS + 1)
        assertEquals(listOf(SoundLoss.SCREEN), lost)
    }

    @Test
    fun `一开始就没接 HDMI 的电视机不停`() = runTest {
        rules(SoundOutput(SoundOutputKind.SPEAKER)).onHdmi(plugged = false)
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
        val rules = rules(SoundOutput(SoundOutputKind.OTHER))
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
        rules(SoundOutput(SoundOutputKind.OTHER)).onBecomingNoisy()
        assertEquals(listOf(SoundLoss.HEADPHONES), lost)
    }

    @Test
    fun `接着 HDMI 时耳机断开，系统不发广播，按断开的设备停`() = runTest {
        val rules = rules()
        rules.onHdmi(plugged = true)
        rules.onRemoved(headphones)
        settle()
        assertEquals(listOf(SoundLoss.HEADPHONES), lost)
    }

    @Test
    fun `先换到电视喇叭、后说断开的也停；早就换走了的不停`() = runTest {
        val rules = rules()
        rules.onOutput(SoundOutput(SoundOutputKind.HDMI))
        advanceTimeBy(500)
        rules.onRemoved(headphones)
        settle()
        assertEquals(listOf(SoundLoss.HEADPHONES), lost)

        lost.clear()
        rules.onOutput(headphones)
        rules.onOutput(SoundOutput(SoundOutputKind.HDMI))
        advanceTimeBy(SoundLossRules.JUST_CHANGED_MS)
        rules.onRemoved(headphones)
        settle()
        assertEquals(emptyList<SoundLoss>(), lost)
    }

    @Test
    fun `断开的不是正在出声的，或者不是耳机、音箱，不停`() = runTest {
        rules().onRemoved(SoundOutput(SoundOutputKind.BLUETOOTH, "手柄"))
        rules(SoundOutput(SoundOutputKind.ARC)).onRemoved(SoundOutput(SoundOutputKind.ARC))
        rules(SoundOutput(SoundOutputKind.HDMI)).onRemoved(SoundOutput(SoundOutputKind.HDMI))
        settle()
        assertEquals(emptyList<SoundLoss>(), lost)
    }

    @Test
    fun `从一个蓝牙耳机换到另一个时不停`() = runTest {
        val rules = rules()
        // 系统先断开前一个，再接上后一个
        rules.onRemoved(headphones)
        advanceTimeBy(200)
        others = true
        settle()
        assertEquals(emptyList<SoundLoss>(), lost)
    }

    @Test
    fun `两种通知都来时只停一次，离开播放页后不再停`() = runTest {
        val rules = rules()
        rules.onRemoved(headphones)
        rules.onBecomingNoisy()
        settle()
        assertEquals(listOf(SoundLoss.HEADPHONES), lost)

        rules.onRemoved(headphones)
        rules.forget()
        settle()
        assertEquals(1, lost.size)
    }
}
