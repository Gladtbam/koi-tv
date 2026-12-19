package io.github.gladtbam.koi.feature.player

import androidx.media3.common.PlaybackException
import io.github.gladtbam.koi.core.model.AudioTrack
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.SubtitleTrack
import io.github.gladtbam.koi.player.engine.PlayerTrack
import io.github.gladtbam.koi.player.engine.TrackMatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerLogicTest {

    @Test
    fun `短按走 10 秒，按住逐级加速`() {
        assertEquals(10_000L, SeekSteps.stepMillis(0))
        assertNull(SeekSteps.stepMillis(1))
        assertEquals(10_000L, SeekSteps.stepMillis(4))
        assertEquals(30_000L, SeekSteps.stepMillis(20))
        assertEquals(60_000L, SeekSteps.stepMillis(60))
    }

    @Test
    fun `跳转位置限制在片子范围内`() {
        assertEquals(0L, SeekSteps.target(5_000, 10_000, forward = false, durationMillis = 60_000))
        assertEquals(59_000L, SeekSteps.target(55_000, 10_000, forward = true, durationMillis = 60_000))
        assertEquals(20_000L, SeekSteps.target(10_000, 10_000, forward = true, durationMillis = null))
    }

    @Test
    fun `按错误代码分类`() {
        assertEquals(PlaybackErrorKind.NETWORK, playbackErrorKind(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED))
        assertEquals(PlaybackErrorKind.NETWORK, playbackErrorKind(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS))
        assertEquals(PlaybackErrorKind.READ, playbackErrorKind(PlaybackException.ERROR_CODE_IO_UNSPECIFIED))
        assertEquals(PlaybackErrorKind.READ, playbackErrorKind(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE))
        assertEquals(PlaybackErrorKind.FILE, playbackErrorKind(PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED))
        assertEquals(PlaybackErrorKind.DECODER, playbackErrorKind(PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED))
        assertEquals(PlaybackErrorKind.AUDIO_OUTPUT, playbackErrorKind(PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED))
        assertEquals(PlaybackErrorKind.UNKNOWN, playbackErrorKind(PlaybackException.ERROR_CODE_UNSPECIFIED))
    }

    @Test
    fun `轨道面板标出播放器读不到或不能解码的轨道`() {
        val version = MediaVersion(
            id = "v", name = "v", container = "mkv", sizeBytes = null, bitrate = null, video = null,
            audioTracks = listOf(audio(1), audio(2), audio(3)),
            subtitleTracks = listOf(subtitle(4), subtitle(5)),
            defaultAudioIndex = null, defaultSubtitleIndex = null,
        )
        val match = TrackMatch(
            audio = mapOf(
                1 to track(0, PlayerTrack.Type.AUDIO, supported = true, selected = true),
                2 to track(1, PlayerTrack.Type.AUDIO, supported = false, selected = false),
            ),
            subtitles = mapOf(5 to track(2, PlayerTrack.Type.TEXT, supported = true, selected = true)),
        )

        assertEquals(
            listOf(true, false, false),
            audioOptions(version, match, serverStream = false, canTranscode = false).map { it.available },
        )
        assertEquals(listOf(false, true), subtitleOptions(version, match).map { it.available })
        assertEquals(1, selectedAudio(match))
        assertEquals(5, selectedSubtitle(match))
    }

    @Test
    fun `设备解不了的音轨可以请服务器转码，转码时每条都能选`() {
        val version = MediaVersion(
            id = "v", name = "v", container = "mkv", sizeBytes = null, bitrate = null, video = null,
            audioTracks = listOf(audio(1), audio(2)),
            subtitleTracks = emptyList(),
            defaultAudioIndex = null, defaultSubtitleIndex = null,
        )
        val match = TrackMatch(
            audio = mapOf(1 to track(0, PlayerTrack.Type.AUDIO, supported = true, selected = true)),
            subtitles = emptyMap(),
        )

        val direct = audioOptions(version, match, serverStream = false, canTranscode = true)
        assertEquals(listOf(true, true), direct.map { it.available })
        assertEquals(listOf(false, true), direct.map { it.viaServer })

        val stream = audioOptions(version, match, serverStream = true, canTranscode = true)
        assertEquals(listOf(true, true), stream.map { it.available })
        assertEquals(listOf(false, false), stream.map { it.viaServer })
    }

    @Test
    fun `音轨全都播放不了时才算没有声音`() {
        assertFalse(hasNoPlayableAudio(emptyList()))
        assertFalse(hasNoPlayableAudio(listOf(AudioOption(audio(1), available = false), AudioOption(audio(2), available = true))))
        assertTrue(hasNoPlayableAudio(listOf(AudioOption(audio(1), available = false), AudioOption(audio(2), available = false))))
    }

    private fun audio(index: Int) =
        AudioTrack(index, codec = "aac", profile = null, language = null, title = null, channels = 2, isDefault = false)

    private fun subtitle(index: Int) = SubtitleTrack(
        index, codec = "ass", language = null, title = null,
        isDefault = false, isForced = false, isExternal = false, isHearingImpaired = false,
    )

    private fun track(group: Int, type: PlayerTrack.Type, supported: Boolean, selected: Boolean) =
        PlayerTrack(group, type, formatId = "$group", language = null, supported = supported, selected = selected)
}
