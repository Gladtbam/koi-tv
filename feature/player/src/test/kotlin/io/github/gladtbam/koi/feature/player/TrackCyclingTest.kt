package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.model.AudioTrack
import io.github.gladtbam.koi.core.model.SubtitleTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TrackCyclingTest {

    private fun subtitle(index: Int, available: Boolean = true) = SubtitleOption(
        SubtitleTrack(
            index,
            codec = "ass",
            language = null,
            title = null,
            isDefault = false,
            isForced = false,
            isExternal = false,
            isHearingImpaired = false,
        ),
        available,
    )

    private fun audio(index: Int, available: Boolean = true) = AudioOption(
        AudioTrack(
            index,
            codec = "aac",
            profile = null,
            language = null,
            title = null,
            channels = 2,
            isDefault = false,
        ),
        available,
    )

    @Test
    fun `字幕按顺序换，最后一条之后关闭，关闭之后回到第一条`() {
        val options = listOf(subtitle(3), subtitle(4, available = false), subtitle(5))
        assertEquals(5, TrackCycling.nextSubtitle(options, 3))
        assertNull(TrackCycling.nextSubtitle(options, 5))
        assertEquals(3, TrackCycling.nextSubtitle(options, null))
    }

    @Test
    fun `没有能选的字幕时不换`() {
        assertNull(TrackCycling.nextSubtitle(listOf(subtitle(3, available = false)), null))
        assertNull(TrackCycling.nextSubtitle(emptyList(), null))
    }

    @Test
    fun `音轨跳过播放不了的，只有一条时不换`() {
        val options = listOf(audio(1), audio(2, available = false), audio(3))
        assertEquals(3, TrackCycling.nextAudio(options, 1))
        assertEquals(1, TrackCycling.nextAudio(options, 3))
        assertNull(TrackCycling.nextAudio(listOf(audio(1), audio(2, available = false)), 1))
    }
}
