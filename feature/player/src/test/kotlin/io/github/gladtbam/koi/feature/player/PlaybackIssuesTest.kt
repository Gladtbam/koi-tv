package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.model.DynamicRange
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.VideoStream
import io.github.gladtbam.koi.player.engine.AudioDecoding
import io.github.gladtbam.koi.player.engine.AudioDiagnostics
import io.github.gladtbam.koi.player.engine.DecoderInfo
import io.github.gladtbam.koi.player.engine.DecoderKind
import io.github.gladtbam.koi.player.engine.DeviceTier
import io.github.gladtbam.koi.player.engine.DiagnosticsSnapshot
import io.github.gladtbam.koi.player.engine.SubtitleDiagnostics
import io.github.gladtbam.koi.player.engine.SubtitleRenderer
import io.github.gladtbam.koi.player.engine.VideoDiagnostics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackIssuesTest {

    private val version = MediaVersion(
        id = "v",
        name = "某部动画 S01E01",
        container = "MKV",
        sizeBytes = null,
        bitrate = null,
        video = VideoStream(
            codec = "HEVC",
            profile = "Main 10",
            width = 3840,
            height = 2160,
            bitDepth = 10,
            frameRate = 23.976f,
            dynamicRange = DynamicRange.HDR10,
        ),
        audioTracks = emptyList(),
        subtitleTracks = emptyList(),
        defaultAudioIndex = null,
        defaultSubtitleIndex = null,
    )

    private fun snapshot(subtitle: SubtitleDiagnostics? = null) = DiagnosticsSnapshot(
        video = VideoDiagnostics(
            codec = "hevc",
            width = 1920,
            height = 1080,
            frameRate = 24f,
            bitDepth = 8,
            hdr = null,
            hdrConversion = null,
            decoder = DecoderInfo("c2.android.hevc.decoder", DecoderKind.SOFTWARE),
            renderedFrames = 100,
            droppedFrames = 3,
        ),
        audio = AudioDiagnostics(
            codec = "eac3",
            channels = 6,
            sampleRate = 48_000,
            decoding = AudioDecoding.Passthrough,
            output = null,
        ),
        subtitle = subtitle,
        bufferedMs = 0,
        fontSubstitutions = null,
        deviceTier = DeviceTier.LOW,
        displayHdr = emptyList(),
    )

    @Test
    fun `播放器读到的格式优先，不带片名`() {
        val details = playbackIssueDetails(snapshot(), version)
        assertEquals("mkv", details["container"])
        assertEquals("hevc", details["video.codec"])
        assertEquals("1920x1080", details["video.size"])
        assertEquals("c2.android.hevc.decoder", details["video.decoder"])
        assertEquals("software", details["video.decoder_kind"])
        assertEquals("passthrough", details["audio.decoding"])
        assertEquals("low", details["device.tier"])
        assertNull(details["video.profile"])
        assertFalse(details.values.any { "某部动画" in it })
    }

    @Test
    fun `播放器没读到视频时用服务器给的信息`() {
        val details = playbackIssueDetails(null, version)
        assertEquals("hevc", details["video.codec"])
        assertEquals("Main 10", details["video.profile"])
        assertEquals("3840x2160", details["video.size"])
        assertEquals("23.976", details["video.fps"])
        assertEquals("hdr10", details["video.range"])
    }

    @Test
    fun `ASS 字幕降档或漏帧多时才报告`() {
        fun libass(level: Int, missed: Int) =
            snapshot(SubtitleDiagnostics("ass", SubtitleRenderer.LIBASS, level, 500, 0, missed, renderSize = null))
        assertFalse(snapshot().subtitleStruggled())
        assertFalse(libass(level = 0, missed = 2).subtitleStruggled())
        assertTrue(libass(level = 1, missed = 0).subtitleStruggled())
        assertTrue(libass(level = 0, missed = 30).subtitleStruggled())
        assertFalse(
            snapshot(SubtitleDiagnostics("pgs", SubtitleRenderer.MEDIA3, 0, 0, 0, 99, renderSize = null))
                .subtitleStruggled(),
        )
    }
}
