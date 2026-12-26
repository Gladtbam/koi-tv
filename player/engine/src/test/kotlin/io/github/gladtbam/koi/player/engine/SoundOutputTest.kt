package io.github.gladtbam.koi.player.engine

import android.media.AudioDeviceInfo
import io.github.gladtbam.koi.core.model.SoundOutput
import io.github.gladtbam.koi.core.model.SoundOutputKind
import org.junit.Assert.assertEquals
import org.junit.Test

class SoundOutputTest {

    private fun of(type: Int, name: String? = null) = soundOutput(type, name, model = "Mi Box S")

    @Test
    fun `同一类设备不同的类型记在一起`() {
        assertEquals(SoundOutput(SoundOutputKind.ARC), of(AudioDeviceInfo.TYPE_HDMI_ARC))
        assertEquals(SoundOutput(SoundOutputKind.ARC), of(AudioDeviceInfo.TYPE_HDMI_EARC))
        assertEquals(SoundOutput(SoundOutputKind.HDMI), of(AudioDeviceInfo.TYPE_HDMI))
        assertEquals(SoundOutput(SoundOutputKind.SPEAKER), of(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER))
        assertEquals(SoundOutput(SoundOutputKind.DIGITAL), of(AudioDeviceInfo.TYPE_LINE_DIGITAL))
        assertEquals(SoundOutput(SoundOutputKind.OTHER), of(9999))
    }

    @Test
    fun `蓝牙和 USB 设备按名字分开`() {
        assertEquals("BLUETOOTH:JBL Flip 5", of(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, " JBL Flip 5 ").key)
        assertEquals("BLUETOOTH:JBL Flip 5", of(AudioDeviceInfo.TYPE_BLE_SPEAKER, "JBL Flip 5").key)
        assertEquals("USB:DAC", of(AudioDeviceInfo.TYPE_USB_HEADSET, "DAC").key)
    }

    @Test
    fun `没有名字时系统给的是电视的型号，不当作名字`() {
        assertEquals("BLUETOOTH", of(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "Mi Box S").key)
        assertEquals("BLUETOOTH", of(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "").key)
        assertEquals("BLUETOOTH", of(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP).key)
    }

    @Test
    fun `别的设备的名字不要`() {
        assertEquals("HDMI", of(AudioDeviceInfo.TYPE_HDMI, "HDMI 1").key)
    }
}
