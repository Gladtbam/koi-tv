package io.github.gladtbam.koi.player.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class DeviceTierTest {

    private val gib = 1024L * 1024 * 1024

    @Test
    fun `2 GB 的 64 位盒子归入低档`() {
        assertEquals(
            DeviceTier.LOW,
            DeviceTier.classify((1.8 * gib).toLong(), isLowRamDevice = false, supports64Bit = true),
        )
    }

    @Test
    fun `3 GB 的 64 位盒子归入中档`() {
        assertEquals(
            DeviceTier.MID,
            DeviceTier.classify((2.8 * gib).toLong(), isLowRamDevice = false, supports64Bit = true),
        )
    }

    @Test
    fun `4 GB 的 64 位盒子归入高档`() {
        assertEquals(
            DeviceTier.HIGH,
            DeviceTier.classify((3.7 * gib).toLong(), isLowRamDevice = false, supports64Bit = true),
        )
    }

    @Test
    fun `32 位系统不论内存多大都归入低档`() {
        assertEquals(DeviceTier.LOW, DeviceTier.classify(4 * gib, isLowRamDevice = false, supports64Bit = false))
    }

    @Test
    fun `系统标记为低内存设备时归入低档`() {
        assertEquals(DeviceTier.LOW, DeviceTier.classify(4 * gib, isLowRamDevice = true, supports64Bit = true))
    }

    @Test
    fun `缓冲不超过系统给应用的内存上限的三分之一`() {
        assertEquals(32, DeviceTier.LOW.bufferMegabytes(memoryClass = 96))
        assertEquals(16, DeviceTier.LOW.bufferMegabytes(memoryClass = 48))
        assertEquals(48, DeviceTier.MID.bufferMegabytes(memoryClass = 192))
        assertEquals(42, DeviceTier.MID.bufferMegabytes(memoryClass = 128))
        assertEquals(64, DeviceTier.HIGH.bufferMegabytes(memoryClass = 256))
    }
}
