package io.github.gladtbam.koi.player.engine

import io.github.gladtbam.koi.core.model.SoundOutput
import io.github.gladtbam.koi.core.model.SoundOutputKind
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OutputForcingTest {
    private val hdmi = SoundOutput(SoundOutputKind.HDMI)
    private val bluetooth = SoundOutput(SoundOutputKind.BLUETOOTH, "耳机")
    private val forcing = OutputForcing()

    @Test
    fun `声音本来就从选的设备出来时不用告诉系统，去了别处才告诉`() {
        forcing.onChosen(hdmi, current = hdmi)
        assertFalse(forcing.forced)
        assertFalse(forcing.onChanged(hdmi, current = hdmi, connected = true))
        assertTrue("连上了蓝牙", forcing.onChanged(hdmi, current = bluetooth, connected = true))
        assertTrue(forcing.forced)
        assertFalse("已经告诉过", forcing.onChanged(hdmi, current = hdmi, connected = true))
        assertTrue("告诉过以后一直用它", forcing.forced)
    }

    @Test
    fun `选了别的设备马上告诉，恢复自动后不再告诉`() {
        forcing.onChosen(bluetooth, current = hdmi)
        assertTrue(forcing.forced)
        forcing.onChosen(null, current = bluetooth)
        assertFalse(forcing.forced)
        assertFalse(forcing.onChanged(null, current = hdmi, connected = false))
    }

    @Test
    fun `选的设备断开时由系统决定，再接上时又用它`() {
        forcing.onChosen(hdmi, current = hdmi)
        assertFalse(forcing.onChanged(hdmi, current = bluetooth, connected = false))
        assertTrue(forcing.onChanged(hdmi, current = bluetooth, connected = true))
    }

    @Test
    fun `接上或断开了设备后先由系统决定，声音去了别处再告诉`() {
        forcing.onChosen(hdmi, current = bluetooth)
        forcing.release()
        assertFalse(forcing.forced)
        assertFalse("蓝牙断开后默认的就是它", forcing.onChanged(hdmi, current = hdmi, connected = true))
        assertTrue(forcing.onChanged(hdmi, current = bluetooth, connected = true))
    }

    @Test
    fun `开不了的只记在那个设备上`() {
        var output = hdmi
        val refusals = OutputRefusals { output }
        refusals.add()
        assertTrue(refusals.isRefused)
        output = bluetooth
        assertFalse(refusals.isRefused)
        output = hdmi
        refusals.clear()
        assertFalse(refusals.isRefused)
    }
}
