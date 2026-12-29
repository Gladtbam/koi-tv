package io.github.gladtbam.koi.player.ffmpeg

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BadPacketsTest {
    private val packets = BadPackets()

    @Test
    fun `一帧都没解出来就报错的，马上换别的办法`() {
        assertFalse(packets.onInvalidData())
        assertTrue(packets.onOtherError())
    }

    @Test
    fun `放了一阵以后出的错当作坏数据跳过，一直解不出来才报错`() {
        packets.onFrame()
        repeat(BadPackets.MAX_IN_A_ROW - 1) {
            assertFalse(if (it % 2 == 0) packets.onOtherError() else packets.onInvalidData())
        }
        packets.onFrame()
        repeat(BadPackets.MAX_IN_A_ROW - 1) { assertFalse(packets.onOtherError()) }
        packets.onFlush()
        repeat(BadPackets.MAX_IN_A_ROW - 1) { assertFalse(packets.onInvalidData()) }
        assertTrue(packets.onOtherError())
    }
}
