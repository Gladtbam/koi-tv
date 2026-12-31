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

    @Test
    fun `可以选的每个设备只列一次，不列只能通话的和不认识的`() {
        val devices = listOf(
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO to "WH-1000XM5",
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP to "WH-1000XM5",
            AudioDeviceInfo.TYPE_BLE_HEADSET to "WH-1000XM5",
            AudioDeviceInfo.TYPE_BUILTIN_EARPIECE to null,
            AudioDeviceInfo.TYPE_TELEPHONY to null,
            AudioDeviceInfo.TYPE_HDMI to null,
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER to null,
            AudioDeviceInfo.TYPE_USB_DEVICE to "DAC",
        )
        val found = selectable(devices, { it.first }) { of(it.first, it.second) }
        assertEquals(listOf("SPEAKER", "HDMI", "BLUETOOTH:WH-1000XM5", "USB:DAC"), found.keys.map { it.key })
        assertEquals(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, found.values.toList()[2].first)
    }
}
