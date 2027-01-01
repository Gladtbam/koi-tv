package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.data.PlaybackSettings
import io.github.gladtbam.koi.core.data.RecentBandwidth
import io.github.gladtbam.koi.core.data.traits
import io.github.gladtbam.koi.core.model.Bandwidth
import io.github.gladtbam.koi.core.model.PlaybackPermissions
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.StreamQuality
import io.github.gladtbam.koi.core.model.VideoDecoding
import io.github.gladtbam.koi.core.testing.FakePlaybackMemoryRepository
import io.github.gladtbam.koi.core.testing.FakePlaybackSettingsRepository
import io.github.gladtbam.koi.core.testing.forServers
import io.github.gladtbam.koi.core.testing.testSession
import io.github.gladtbam.koi.player.engine.DecodeFailure
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlayPlansTest {
    private val stage = stage()
    private val playing get() = stage.playing!!
    private val settings = FakePlaybackSettingsRepository(PlaybackSettings(lowerQualityOnSlowNetwork = true))
    private val memory = FakePlaybackMemoryRepository()
    private val denied = mutableListOf<Session>()
    private val measured = Bandwidth(total = 50_000_000)
    private val recent = Bandwidth(total = 5_000_000)

    private fun TestScope.plans() = PlayPlans(
        stage,
        this,
        settings.forServers(),
        memory,
        RecentBandwidth { recent },
        { measured },
        { denied += it },
    )

    private fun session(permissions: PlaybackPermissions?) = testSession.copy(permissions = permissions)

    @Test
    fun `账号不能转码视频时按原画播，不给选画质，也不量网速`() = runTest {
        val plans = plans()
        plans.quality = StreamQuality.P720_3M
        assertEquals(StreamQuality.P720_3M, plans.currentQuality)
        assertTrue(plans.qualityOptions(mediaVersion()).size > 1)

        plans.useAccount(session(PlaybackPermissions.ALL.copy(videoTranscoding = false)))
        assertEquals(StreamQuality.AUTO, plans.currentQuality)
        assertEquals(emptyList<StreamQuality>(), plans.qualityOptions(mediaVersion()))
        assertNull(plans.measureBandwidth(testSession))
        // 只要原样复制的还可以请服务器转
        assertTrue(plans.canSwitchViaServer)
    }

    @Test
    fun `服务器帮不上忙改用软解时放原文件，软解跟不上再请服务器时照选的画质`() = runTest {
        val plans = plans()
        plans.quality = StreamQuality.P720_3M
        playing.autoQuality = StreamQuality.P1080_10M
        playing.softwareFallback = true
        playing.ignoresQuality = true
        assertEquals(StreamQuality.AUTO, plans.of(playing, audioIndex = null).quality)
        assertFalse(plans.loweredForBandwidth)

        playing.decodeFailure = DecodeFailure(video = true, audio = false, tooSlow = true)
        assertEquals(StreamQuality.P1080_10M, plans.of(playing, audioIndex = null).quality)
        assertTrue(plans.loweredForBandwidth)
    }

    @Test
    fun `服务器连流都不肯给过，换一集读到的旧权限不算数`() = runTest {
        val plans = plans()
        plans.useAccount(session(PlaybackPermissions.ALL))
        plans.transcodeDenied(testSession)
        runCurrent()
        assertEquals(listOf(testSession), denied)
        plans.useAccount(session(PlaybackPermissions.ALL))
        assertFalse(plans.canSwitchViaServer)
        assertEquals(PlaybackPermissions.NONE, plans.of(playing, 1).permissions)
    }

    @Test
    fun `按网速降的画质代替原画，手动选过就不再量`() = runTest {
        val plans = plans()
        plans.quality = StreamQuality.AUTO
        assertEquals(measured, plans.measureBandwidth(testSession))
        // 正在播放时只用量过的，免得和播放抢网速
        assertEquals(recent, plans.measureBandwidth(testSession, whilePlaying = true))
        playing.autoQuality = StreamQuality.P1080_10M
        assertEquals(StreamQuality.P1080_10M, plans.currentQuality)
        assertTrue(plans.of(playing, 1).loweredForBandwidth)
        plans.qualityPicked = true
        assertNull(plans.measureBandwidth(testSession))
    }

    @Test
    fun `硬解出错改用软解时，不照按剧记住的解码方式`() = runTest {
        val plans = plans()
        playing.videoDecoding = VideoDecoding.SERVER
        playing.decodeFailure = DecodeFailure(video = true, audio = false)
        playing.transcodeFailed(SourceChoice.Failed(ServerError.TRANSCODE_NOT_ALLOWED))
        plans.of(playing, 2).let {
            assertEquals(VideoDecoding.SERVER, it.decoding)
            assertEquals(playing.decodeFailure, it.failure)
            assertTrue(it.serverRefused)
            assertEquals(2, it.audioIndex)
        }
        playing.softwareFallback = true
        assertEquals(VideoDecoding.SOFTWARE, plans.of(playing, 2).decoding)
    }

    @Test
    fun `提前看下一集怎么播时，照记住的音轨、解码方式和量过的网速`() = runTest {
        val plans = plans()
        val version = mediaVersion(listOf(audioTrack(1, "jpn"), audioTrack(2, "chi"))).copy(bitrate = 20_000_000)
        val next = itemDetail(episode("e2"), version)
        memory.rememberAudio(testSession, playing.group, version.audioTracks[1].traits())
        memory.rememberVideoDecoding(testSession, playing.group, VideoDecoding.SOFTWARE)
        val plan = plans.ahead(testSession, next, version)
        assertEquals(2, plan.audioIndex)
        assertEquals(VideoDecoding.SOFTWARE, plan.decoding)
        assertEquals(StreamQuality.P720_3M, plan.quality)

        plans.qualityPicked = true
        plans.quality = StreamQuality.P720_6M
        assertEquals(StreamQuality.P720_6M, plans.ahead(testSession, next, version).quality)
    }

    @Test
    fun `几个连接一起才读得过来时，请服务器转的流按一个连接的网速选画质`() = runTest {
        val playing = playing(version = mediaVersion().copy(bitrate = 15_000_000)).also { stage.playing = it }
        val bandwidth = Bandwidth(total = 50_000_000, single = 8_000_000)
        val plans =
            PlayPlans(stage, this, settings.forServers(), memory, RecentBandwidth { bandwidth }, { bandwidth }, {})
        plans.quality = StreamQuality.AUTO
        plans.of(playing, 1).let {
            assertEquals(StreamQuality.AUTO, it.quality)
            assertEquals(StreamQuality.P720_3M, it.streamQuality)
        }
        // 已经降过、手动选过、不能转码时照原来的
        playing.autoQuality = StreamQuality.P1080_10M
        assertNull(plans.of(playing, 1).streamQuality)
        playing.autoQuality = null
        plans.qualityPicked = true
        assertNull(plans.of(playing, 1).streamQuality)
        plans.qualityPicked = false
        plans.useAccount(session(PlaybackPermissions.ALL.copy(videoTranscoding = false)))
        assertNull(plans.of(playing, 1).streamQuality)
    }

    @Test
    fun `服务器转的 HEVC 出过错，这次观看内都只要 H_264，提前看下一集时也一样`() = runTest {
        val plans = plans()
        assertFalse(plans.of(playing, 1).avoidHevc)
        plans.avoidHevc = true
        assertTrue(plans.of(playing, 1).avoidHevc)
        assertTrue(plans.ahead(testSession, itemDetail(episode("e2")), mediaVersion()).avoidHevc)
    }

    @Test
    fun `没选过画质时接下来的一集用默认画质，和上一集用的不同也一样；选过的一直用`() = runTest {
        settings.settings.value = settings.current.copy(defaultQuality = StreamQuality.P720_3M)
        val plans = plans()
        plans.quality = StreamQuality.AUTO
        assertEquals(StreamQuality.P720_3M, plans.qualityFor(testSession))
        assertNull("默认画质不是原画，不用量", plans.measureBandwidth(testSession))
        assertEquals(StreamQuality.P720_3M, plans.ahead(testSession, itemDetail(episode("e2")), mediaVersion()).quality)
        plans.qualityPicked = true
        assertEquals(StreamQuality.AUTO, plans.qualityFor(testSession))
    }

    @Test
    fun `连外网地址时，下一集按外网的默认画质算`() = runTest {
        settings.update { it.copy(awayQuality = StreamQuality.P720_3M, lowerQualityOnSlowNetwork = false) }
        suspend fun quality(away: Boolean) = PlayPlans(
            stage,
            backgroundScope,
            settings.forServers(away),
            memory,
            RecentBandwidth { null },
            { null },
            { },
        ).ahead(testSession, itemDetail(episode("e2")), mediaVersion()).quality
        assertEquals(StreamQuality.P720_3M, quality(away = true))
        assertEquals(StreamQuality.AUTO, quality(away = false))
    }
}
