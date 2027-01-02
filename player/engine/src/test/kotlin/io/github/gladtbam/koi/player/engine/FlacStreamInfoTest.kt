package io.github.gladtbam.koi.player.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FlacStreamInfoTest {

    @Test
    fun `reads STREAMINFO from the initialization data`() {
        val info = FlacStreamInfo.of(flacFormat(flacCodecPrivate(channels = 6, bitsPerSample = 24)))
        assertEquals(6, info?.channels)
        assertEquals(24, info?.bitsPerSample)
        // 最后一块的标志位不影响
        assertEquals(16, FlacStreamInfo.read(flacCodecPrivate(bitsPerSample = 16, blockType = 0x80))?.bitsPerSample)
    }

    @Test
    fun `ignores data that is not a FLAC stream header`() {
        val valid = flacCodecPrivate()
        assertNull(FlacStreamInfo.read(valid.copyOfRange(0, 20)))
        assertNull(FlacStreamInfo.read(byteArrayOf(0) + valid.copyOfRange(1, valid.size)))
        assertNull(FlacStreamInfo.read(flacCodecPrivate(blockType = 4)))
    }
}
