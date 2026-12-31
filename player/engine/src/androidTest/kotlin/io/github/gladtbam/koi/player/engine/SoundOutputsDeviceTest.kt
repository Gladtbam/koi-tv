package io.github.gladtbam.koi.player.engine

import android.media.AudioDeviceInfo
import androidx.media3.common.MimeTypes
import androidx.test.platform.app.InstrumentationRegistry
import io.github.gladtbam.koi.core.model.SoundOutput
import io.github.gladtbam.koi.core.model.SoundOutputKind
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 系统报告的输出设备能认出来、选得上。模拟器上只有喇叭。 */
class SoundOutputsDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val speaker = SoundOutput(SoundOutputKind.SPEAKER)

    @Test
    fun 选了接着的设备就交给播放器_没接着的和自动都由系统决定() {
        val outputs = SoundOutputs(instrumentation.targetContext)
        val used = mutableListOf<AudioDeviceInfo?>()
        val follower = SoundOutputFollower(outputs) { used += it }
        instrumentation.runOnMainSync {
            outputs.choose(speaker)
            follower.start()
        }
        // 开始留意以后，系统才报告接着哪些
        runBlocking { withTimeout(5_000) { outputs.connected.first { speaker in it } } }
        instrumentation.waitForIdleSync()
        assertEquals(listOf(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER), used.map { it?.type })

        instrumentation.runOnMainSync { outputs.choose(SoundOutput(SoundOutputKind.BLUETOOTH, "没接着")) }
        assertNull(used.last())
        instrumentation.runOnMainSync {
            outputs.choose(speaker)
            follower.release()
            outputs.choose(null)
        }
        assertEquals(3, used.size)
        assertNull(outputs.chosenDevice)
    }

    @Test
    fun 告诉了系统用哪个设备时_直通看它支不支持_开不了的记下来() {
        val outputs = SoundOutputs(instrumentation.targetContext)
        val follower = SoundOutputFollower(outputs) {}
        instrumentation.runOnMainSync {
            assertTrue(outputs.allowsPassthrough(MimeTypes.AUDIO_AC3))
            assertFalse("没选设备时不归它管", outputs.refusePassthrough())
            outputs.choose(speaker)
            follower.start()
        }
        runBlocking { withTimeout(5_000) { outputs.connected.first { speaker in it } } }
        instrumentation.waitForIdleSync()
        instrumentation.runOnMainSync {
            assertNotNull(outputs.forcedDevice)
            // 解码后的声音不受影响
            assertTrue(outputs.allowsPassthrough(MimeTypes.AUDIO_RAW))
            assertTrue(outputs.refusePassthrough())
            assertFalse(outputs.allowsPassthrough(MimeTypes.AUDIO_AC3))
            assertFalse("记过了", outputs.refusePassthrough())
            outputs.choose(null)
            assertTrue(outputs.allowsPassthrough(MimeTypes.AUDIO_AC3))
            follower.release()
        }
    }
}
