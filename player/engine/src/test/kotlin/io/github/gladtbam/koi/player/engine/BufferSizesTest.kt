package io.github.gladtbam.koi.player.engine

import io.github.gladtbam.koi.core.model.BufferSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BufferSizesTest {

    @Test
    fun `内存小的盒子只有自动`() {
        for (tier in DeviceTier.entries) {
            for (memoryClass in listOf(48, 64, 96, 128)) {
                assertEquals(mapOf(BufferSize.AUTO to tier.bufferMegabytes(memoryClass)), tier.bufferSizes(memoryClass))
            }
        }
    }

    @Test
    fun `内存够时按档位给出更大的缓冲`() {
        assertEquals(
            mapOf(BufferSize.AUTO to 32, BufferSize.LARGE to 48, BufferSize.MAX to 64),
            DeviceTier.LOW.bufferSizes(192),
        )
        assertEquals(
            mapOf(BufferSize.AUTO to 48, BufferSize.LARGE to 72, BufferSize.MAX to 96),
            DeviceTier.MID.bufferSizes(192),
        )
        assertEquals(
            mapOf(BufferSize.AUTO to 64, BufferSize.LARGE to 96, BufferSize.MAX to 128),
            DeviceTier.HIGH.bufferSizes(256),
        )
        assertEquals(
            mapOf(BufferSize.AUTO to 64, BufferSize.LARGE to 128, BufferSize.MAX to 192),
            DeviceTier.HIGH.bufferSizes(512),
        )
    }

    @Test
    fun `和自动差不多的档不列出来`() {
        // 较大只多 8 MB，只留最大
        assertEquals(mapOf(BufferSize.AUTO to 48, BufferSize.MAX to 64), DeviceTier.MID.bufferSizes(160))
    }

    @Test
    fun `不管上限是多少，都给别的留够内存`() {
        for (tier in DeviceTier.entries) {
            for (memoryClass in 32..1024) {
                val sizes = tier.bufferSizes(memoryClass)
                val auto = sizes.getValue(BufferSize.AUTO)
                assertEquals(tier.bufferMegabytes(memoryClass), auto)
                for ((size, megabytes) in sizes) {
                    if (size == BufferSize.AUTO) continue
                    assertTrue(megabytes >= auto + 16)
                    assertTrue(megabytes <= memoryClass / 2 && memoryClass - megabytes >= 96)
                }
                assertEquals(sizes.values.sorted(), sizes.values.toList())
            }
        }
    }
}
