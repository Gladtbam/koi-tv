package io.github.gladtbam.koi.player.engine

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import io.github.gladtbam.koi.core.model.StereoSide
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StereoSideAudioProcessorTest {

    private fun kept(side: StereoSide, length: Int = 6): ShortArray =
        shortArrayOf(1, -1, 2, -2, 3, -3).also { StereoSideAudioProcessor.keepSide(it, length, side) }

    @Test
    fun `只听一边时两个声道都放那一边`() {
        assertArrayEquals(shortArrayOf(1, -1, 2, -2, 3, -3), kept(StereoSide.BOTH))
        assertArrayEquals(shortArrayOf(1, 1, 2, 2, 3, 3), kept(StereoSide.LEFT))
        assertArrayEquals(shortArrayOf(-1, -1, -2, -2, -3, -3), kept(StereoSide.RIGHT))
    }

    @Test
    fun `只改这一次给的数据`() {
        assertArrayEquals(shortArrayOf(1, 1, 2, 2, 3, -3), kept(StereoSide.LEFT, length = 4))
    }

    @Test
    fun `只管立体声，单声道和多声道不经过`() {
        val processor = StereoSideAudioProcessor()
        fun handles(channels: Int): Boolean {
            processor.configure(AudioFormat(48_000, channels, C.ENCODING_PCM_16BIT))
            return processor.isActive
        }
        assertTrue(handles(2))
        assertFalse(handles(1))
        assertFalse(handles(6))
    }
}
