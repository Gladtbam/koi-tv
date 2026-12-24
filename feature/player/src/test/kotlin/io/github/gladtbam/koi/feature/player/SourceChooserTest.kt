package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.model.HdrVideoMode
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.PlayMethod
import io.github.gladtbam.koi.core.model.PlaybackPermissions
import io.github.gladtbam.koi.core.model.PlaybackService
import io.github.gladtbam.koi.core.model.PlaybackSource
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.StreamQuality
import io.github.gladtbam.koi.core.model.TranscodeRequest
import io.github.gladtbam.koi.core.model.VideoDecoding
import io.github.gladtbam.koi.core.testing.testSession
import io.github.gladtbam.koi.core.testing.unused
import io.github.gladtbam.koi.player.engine.DecodeFailure
import io.github.gladtbam.koi.player.engine.DecodeOptions
import io.github.gladtbam.koi.player.engine.DecodingAbility
import io.github.gladtbam.koi.player.engine.HdrOutput
import io.github.gladtbam.koi.player.engine.PlaybackDevice
import io.github.gladtbam.koi.player.engine.TranscodeReason
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceChooserTest {

    /** 判断规则在 player:engine 里测过，这里只看问设备时带上了什么、答案怎么用。 */
    private class Device : PlaybackDevice {
        var reason: (StreamQuality, DecodeOptions) -> TranscodeReason? = { _, _ -> null }
        var reencodes = false
        var hdr: (HdrVideoMode, serverAllowed: Boolean) -> HdrOutput = { _, _ -> HdrOutput.ORIGINAL }

        override fun hdrOutput(version: MediaVersion, mode: HdrVideoMode, serverAllowed: Boolean) = hdr(mode, serverAllowed)

        override fun softwareDecoding(version: MediaVersion) = DecodingAbility.OK

        override fun videoDecoding(version: MediaVersion, chosen: VideoDecoding, serverAllowed: Boolean) =
            if (chosen == VideoDecoding.SERVER && !serverAllowed) VideoDecoding.AUTO else chosen

        override fun directPlayReason(version: MediaVersion, audioIndex: Int?, quality: StreamQuality, options: DecodeOptions) =
            reason(quality, options)

        override fun reencodesVideo(version: MediaVersion, failedVideo: Boolean, quality: StreamQuality, options: DecodeOptions) = reencodes

        override fun transcodeRequest(
            version: MediaVersion,
            audioIndex: Int?,
            failedVideo: Boolean,
            failedAudio: Boolean,
            quality: StreamQuality,
            options: DecodeOptions,
        ) = TranscodeRequest(
            audioIndex = audioIndex,
            videoCodecs = listOf("h264"),
            audioCodecs = listOf("aac"),
            maxWidth = quality.maxWidth ?: 0,
            maxHeight = 0,
            maxBitrate = 0,
            maxAudioChannels = 2,
            allowVideoCopy = !failedVideo,
            allowAudioCopy = !failedAudio,
        )
    }

    private class Server : PlaybackService by unused() {
        var result: ServerResult<PlaybackSource> = ServerResult.Success(stream)
        val requests = mutableListOf<TranscodeRequest>()

        override fun directPlaySource(session: Session, itemId: String, version: MediaVersion) = original

        override suspend fun transcodeSource(session: Session, itemId: String, version: MediaVersion, request: TranscodeRequest) =
            result.also { requests += request }
    }

    private val device = Device()
    private val server = Server()
    private val chooser = SourceChooser(device, server, EmptyCoroutineContext)

    private val plan = PlayPlan(
        version = MediaVersion(
            id = "v", name = "v", container = "mkv", sizeBytes = null, bitrate = null, video = null,
            audioTracks = emptyList(), subtitleTracks = emptyList(), defaultAudioIndex = null, defaultSubtitleIndex = null,
        ),
        audioIndex = 1,
        quality = StreamQuality.AUTO,
        permissions = PlaybackPermissions.ALL,
    )

    private suspend fun choose(plan: PlayPlan) = chooser.choose(testSession, "item", plan)

    private suspend fun ready(plan: PlayPlan) = choose(plan) as SourceChoice.Ready

    @Test
    fun `能直接播放时不请求服务器`() = runTest {
        assertEquals(SourceChoice.Ready(original, reason = null), choose(plan))
        assertTrue(chooser.playsDirectly(plan))
        assertTrue(server.requests.isEmpty())
    }

    @Test
    fun `直接播放时照用户选的软解、由本机转 HDR`() = runTest {
        device.hdr = { _, _ -> HdrOutput.SDR_ON_DEVICE }
        val choice = ready(plan.copy(decoding = VideoDecoding.SOFTWARE))
        assertTrue(choice.convertHdr)
        assertTrue(choice.softwareVideo)
    }

    @Test
    fun `解不了时请服务器转，出过错的那一路不原样转发`() = runTest {
        device.reason = { _, _ -> TranscodeReason.VIDEO }
        assertEquals(SourceChoice.Ready(stream, TranscodeReason.VIDEO), choose(plan))
        assertFalse(chooser.playsDirectly(plan))
        assertEquals(1, server.requests.single().audioIndex)
        assertTrue(server.requests.single().allowVideoCopy)

        val failed = ready(plan.copy(failure = DecodeFailure(video = true, audio = false)))
        assertEquals(TranscodeReason.PLAYBACK_FAILED, failed.reason)
        assertFalse(server.requests.last().allowVideoCopy)
        assertTrue(server.requests.last().allowAudioCopy)
    }

    @Test
    fun `软解跟不上时写明原因，不再看能不能直接播放`() = runTest {
        val slow = DecodeFailure(video = true, audio = false, tooSlow = true)
        assertEquals(TranscodeReason.SLOW_DECODING, ready(plan.copy(failure = slow)).reason)
    }

    @Test
    fun `按网速降的画质和用户选的画质写不同的原因`() = runTest {
        device.reason = { quality, _ -> TranscodeReason.QUALITY.takeIf { quality != StreamQuality.AUTO } }
        val lowered = plan.copy(quality = StreamQuality.P720_3M)
        assertEquals(TranscodeReason.QUALITY, ready(lowered).reason)
        assertEquals(TranscodeReason.BANDWIDTH, ready(lowered.copy(loweredForBandwidth = true)).reason)
    }

    @Test
    fun `权限不够时不请求，只要原样复制的照样请求`() = runTest {
        device.reason = { _, _ -> TranscodeReason.VIDEO }
        val remuxOnly = plan.copy(permissions = PlaybackPermissions(remux = true, videoTranscoding = false, audioTranscoding = false))
        device.reencodes = true
        assertEquals(SourceChoice.Failed(ServerError.TRANSCODE_NOT_ALLOWED, fromServer = false), choose(remuxOnly))
        assertTrue(server.requests.isEmpty())

        device.reencodes = false
        assertEquals(stream, ready(remuxOnly).source)
        // 还没读到权限时当作允许
        device.reencodes = true
        assertEquals(stream, ready(plan.copy(permissions = null)).source)
    }

    @Test
    fun `服务器重新编码了视频，本机就不用再转 HDR、软解`() = runTest {
        device.reason = { _, _ -> TranscodeReason.AUDIO }
        device.hdr = { _, _ -> HdrOutput.SDR_ON_DEVICE }
        val software = plan.copy(decoding = VideoDecoding.SOFTWARE)
        val copied = ready(software)
        assertTrue(copied.convertHdr && copied.softwareVideo)

        device.reencodes = true
        val reencoded = ready(software)
        assertFalse(reencoded.convertHdr || reencoded.softwareVideo)
    }

    @Test
    fun `服务器能转时不软解跟不上的，不能转时跟不上也在本机播`() = runTest {
        val asked = mutableListOf<DecodeOptions>()
        device.reason = { _, options -> null.also { asked += options } }
        choose(plan)
        choose(plan.copy(serverRefused = true))
        choose(plan.copy(permissions = PlaybackPermissions(remux = true, videoTranscoding = false, audioTranscoding = true)))
        assertEquals(listOf(true, false, false), asked.map { it.avoidSlowSoftware })

        // 选了由服务器解码，服务器帮不上时按自动
        asked.clear()
        choose(plan.copy(decoding = VideoDecoding.SERVER))
        choose(plan.copy(decoding = VideoDecoding.SERVER, serverRefused = true))
        assertEquals(listOf(VideoDecoding.SERVER, VideoDecoding.AUTO), asked.map { it.decoding })
    }

    @Test
    fun `HDR 交给服务器转时，直接播放要按只能放 SDR 来判断`() = runTest {
        device.hdr = { _, serverAllowed -> if (serverAllowed) HdrOutput.SDR_ON_SERVER else HdrOutput.SDR_ON_DEVICE }
        device.reason = { _, options -> TranscodeReason.HDR_TO_SDR.takeIf { options.hdrToSdr } }
        assertEquals(TranscodeReason.HDR_TO_SDR, ready(plan).reason)
        assertFalse(chooser.playsDirectly(plan))
        // 服务器帮不上忙时改由本机转
        val direct = chooser.directAnyway(testSession, "item", plan)
        assertEquals(original, direct.source)
        assertNull(direct.reason)
        assertTrue(direct.convertHdr)
    }

    @Test
    fun `服务器不给时说明是服务器说的`() = runTest {
        device.reason = { _, _ -> TranscodeReason.CONTAINER }
        server.result = ServerResult.Failure(ServerError.TRANSCODE_NOT_ALLOWED)
        assertEquals(SourceChoice.Failed(ServerError.TRANSCODE_NOT_ALLOWED, fromServer = true), choose(plan))
        assertEquals(original, chooser.directAnyway(testSession, "item", plan).source)
    }

    private companion object {
        val original = PlaybackSource("http://nas/original", emptyMap(), emptyList())
        val stream = PlaybackSource("http://nas/stream", emptyMap(), emptyList(), method = PlayMethod.TRANSCODE)
    }
}
