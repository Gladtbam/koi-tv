package io.github.gladtbam.koi.feature.player

import androidx.media3.common.PlaybackException
import io.github.gladtbam.koi.core.model.AudioTrack
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.SubtitleTrack
import io.github.gladtbam.koi.core.model.VideoDecoding
import io.github.gladtbam.koi.player.engine.DecodingAbility
import io.github.gladtbam.koi.player.engine.PlayerTrack
import io.github.gladtbam.koi.player.engine.TrackMatch
import io.github.gladtbam.koi.player.engine.TrackMatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerLogicTest {

    @Test
    fun `短按走 10 秒，按住逐级加速`() {
        assertEquals(10_000L, SeekSteps.stepMillis(0, 10_000))
        assertNull(SeekSteps.stepMillis(1, 10_000))
        assertEquals(10_000L, SeekSteps.stepMillis(4, 10_000))
        assertEquals(30_000L, SeekSteps.stepMillis(20, 10_000))
        assertEquals(60_000L, SeekSteps.stepMillis(60, 10_000))
        // 换成 5 秒一步时按同样的倍数加速
        assertEquals(5_000L, SeekSteps.stepMillis(0, 5_000))
        assertEquals(15_000L, SeekSteps.stepMillis(20, 5_000))
        assertEquals(30_000L, SeekSteps.stepMillis(60, 5_000))
    }

    @Test
    fun `跳转位置限制在片子范围内`() {
        assertEquals(0L, SeekSteps.target(5_000, 10_000, forward = false, durationMillis = 60_000))
        assertEquals(59_000L, SeekSteps.target(55_000, 10_000, forward = true, durationMillis = 60_000))
        assertEquals(20_000L, SeekSteps.target(10_000, 10_000, forward = true, durationMillis = null))
    }

    @Test
    fun 一大步是片长的10分之1_最多10分钟() {
        assertEquals(144_000L, SeekSteps.bigStepMillis(1_440_000))
        assertEquals(600_000L, SeekSteps.bigStepMillis(7_200_000))
        assertEquals(600_000L, SeekSteps.bigStepMillis(null))
        assertEquals(600_000L, SeekSteps.bigStepMillis(0))
    }

    @Test
    fun `按错误代码分类`() {
        assertEquals(
            PlaybackErrorKind.NETWORK,
            playbackErrorKind(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED),
        )
        assertEquals(PlaybackErrorKind.NETWORK, playbackErrorKind(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS))
        assertEquals(PlaybackErrorKind.READ, playbackErrorKind(PlaybackException.ERROR_CODE_IO_UNSPECIFIED))
        assertEquals(
            PlaybackErrorKind.READ,
            playbackErrorKind(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE),
        )
        assertEquals(
            PlaybackErrorKind.FILE,
            playbackErrorKind(PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED),
        )
        assertEquals(
            PlaybackErrorKind.DECODER,
            playbackErrorKind(PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED),
        )
        assertEquals(
            PlaybackErrorKind.AUDIO_OUTPUT,
            playbackErrorKind(PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED),
        )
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
            audioOptions(version, match, serverStream = false, viaServer = false).map { it.available },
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

        val direct = audioOptions(version, match, serverStream = false, viaServer = true)
        assertEquals(listOf(true, true), direct.map { it.available })
        assertEquals(listOf(false, true), direct.map { it.viaServer })

        val stream = audioOptions(version, match, serverStream = true, viaServer = true)
        assertEquals(listOf(true, true), stream.map { it.available })
        assertEquals(listOf(false, false), stream.map { it.viaServer })
    }

    @Test
    fun `服务器没列出的轨道也出现在面板里，设备解不了的不能选，也不能请服务器转码`() {
        val version = MediaVersion(
            id = "v", name = "v", container = "mkv", sizeBytes = null, bitrate = null, video = null,
            audioTracks = emptyList(), subtitleTracks = emptyList(),
            defaultAudioIndex = null, defaultSubtitleIndex = null,
        )
        val ac3 = PlayerTrack(
            0, PlayerTrack.Type.AUDIO, formatId = "1", language = "ja", supported = true, selected = true,
            codec = "ac3", label = "Commentary", channels = 6,
        )
        val dts =
            PlayerTrack(1, PlayerTrack.Type.AUDIO, formatId = "2", language = "en", supported = false, selected = false)
        val ass =
            PlayerTrack(
                2,
                PlayerTrack.Type.TEXT,
                formatId = "3",
                language = "zh",
                supported = true,
                selected = false,
                codec = "ass",
            )
        val match = TrackMatch(
            audio = mapOf(TrackMatcher.playerOnlyIndex(0) to ac3, TrackMatcher.playerOnlyIndex(1) to dts),
            subtitles = mapOf(TrackMatcher.playerOnlyIndex(2) to ass),
        )

        val audio = audioOptions(version, match, serverStream = false, viaServer = true)
        assertEquals(listOf(true, false), audio.map { it.available })
        assertEquals(listOf(false, false), audio.map { it.viaServer })
        assertEquals("ac3", audio[0].track.codec)
        assertEquals("Commentary", audio[0].track.title)
        assertEquals(6, audio[0].track.channels)
        assertEquals(TrackMatcher.playerOnlyIndex(0), selectedAudio(match))
        assertEquals(listOf("ass"), subtitleOptions(version, match).map { it.track.codec })
    }

    @Test
    fun `选过的解码方式这一集用不了时按自动，面板里写明原因`() {
        val item = MediaItem(id = "i", name = "i", type = MediaType.EPISODE)
        val state = PlayerUiState.Ready(item = item, videoDecoding = VideoDecoding.SOFTWARE)
        assertEquals(VideoDecoding.AUTO, state.selectedDecoding)
        assertFalse(state.canSelect(VideoDecoding.SOFTWARE))
        assertEquals(R.string.player_video_decoding_software_unsupported, state.decodingDetail(VideoDecoding.SOFTWARE))

        // 以前跟不上的还能选：服务器能转码时会交给服务器
        val slow = state.copy(softwareDecoding = DecodingAbility.TOO_SLOW)
        assertEquals(VideoDecoding.SOFTWARE, slow.selectedDecoding)
        assertTrue(slow.canSelect(VideoDecoding.SOFTWARE))
        assertEquals(R.string.player_video_decoding_software_slow, slow.decodingDetail(VideoDecoding.SOFTWARE))

        // 账号不能转码视频时没有画质可选
        val denied = slow.copy(videoDecoding = VideoDecoding.SERVER, qualityOptions = emptyList())
        assertEquals(VideoDecoding.AUTO, denied.selectedDecoding)
        assertFalse(denied.canSelect(VideoDecoding.SERVER))
        assertEquals(R.string.player_video_decoding_server_no_permission, denied.decodingDetail(VideoDecoding.SERVER))
        assertEquals(R.string.player_video_decoding_software_detail, denied.decodingDetail(VideoDecoding.SOFTWARE))
        assertEquals(
            R.string.player_quality_unavailable,
            slow.copy(transcodeAllowed = false).decodingDetail(VideoDecoding.SERVER),
        )
    }

    @Test
    fun `停在画面上才算暂停，加载、出错和提示睡眠定时时不算`() {
        val paused =
            PlayerUiState.Ready(item = MediaItem(id = "i", name = "i", type = MediaType.MOVIE), isBuffering = false)
        assertTrue(paused.isPaused)
        assertFalse(paused.copy(isPlaying = true).isPaused)
        assertFalse(paused.copy(isBuffering = true).isPaused)
        assertFalse(paused.copy(error = PlayerError.NoMedia).isPaused)
        assertFalse(paused.copy(sleepPromptSeconds = 20).isPaused)
    }

    @Test
    fun `只有播放器读到的轨道序号不发给服务器`() {
        assertEquals(null, TrackMatcher.playerOnlyIndex(3).forServer())
        assertEquals(2, 2.forServer())
        assertEquals(null, (null as Int?).forServer())
    }

    @Test
    fun `音轨全都播放不了时才算没有声音`() {
        assertFalse(hasNoPlayableAudio(emptyList()))
        assertFalse(
            hasNoPlayableAudio(
                listOf(AudioOption(audio(1), available = false), AudioOption(audio(2), available = true)),
            ),
        )
        assertTrue(
            hasNoPlayableAudio(
                listOf(AudioOption(audio(1), available = false), AudioOption(audio(2), available = false)),
            ),
        )
    }

    private fun audio(index: Int) =
        AudioTrack(index, codec = "aac", profile = null, language = null, title = null, channels = 2, isDefault = false)

    private fun subtitle(index: Int) = SubtitleTrack(
        index,
        codec = "ass",
        language = null,
        title = null,
        isDefault = false,
        isForced = false,
        isExternal = false,
        isHearingImpaired = false,
    )

    private fun track(group: Int, type: PlayerTrack.Type, supported: Boolean, selected: Boolean) =
        PlayerTrack(group, type, formatId = "$group", language = null, supported = supported, selected = selected)
}
