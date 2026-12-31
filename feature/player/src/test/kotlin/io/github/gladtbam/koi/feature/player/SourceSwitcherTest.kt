package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.data.RecentBandwidth
import io.github.gladtbam.koi.core.data.subtitles.LocalSubtitles
import io.github.gladtbam.koi.core.model.PlaybackPermissions
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.ServerVideo
import io.github.gladtbam.koi.core.model.StreamQuality
import io.github.gladtbam.koi.core.model.VideoDecoding
import io.github.gladtbam.koi.core.testing.FakePlaybackMemoryRepository
import io.github.gladtbam.koi.core.testing.FakePlaybackSettingsRepository
import io.github.gladtbam.koi.core.testing.forServers
import io.github.gladtbam.koi.core.testing.testSession
import io.github.gladtbam.koi.player.engine.DecodeFailure
import io.github.gladtbam.koi.player.engine.PlayerTrack
import io.github.gladtbam.koi.player.engine.TrackMatch
import io.github.gladtbam.koi.player.engine.TranscodeReason
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class SourceSwitcherTest {
    @get:Rule
    val folder = TemporaryFolder()

    /** 文件里三条音轨：1 正在播，2 设备能解，3 设备解不了。 */
    private val version = mediaVersion(listOf(audioTrack(1, "jpn"), audioTrack(2, "eng"), audioTrack(3, "chi")))
    private val stage = stage(PlayerUiState.Ready(item = episode("e1"), version = version, selectedAudio = 1)).apply {
        playing = playing(version = version)
        source = originalSource
    }
    private val playing: PlayingItem get() = stage.playing!!
    private val ready get() = stage.ready!!

    /** 原画能直接播放，选了别的画质就要服务器转。 */
    private val device = FakePlaybackDevice().apply {
        reason = { quality, _ -> TranscodeReason.QUALITY.takeIf { quality != StreamQuality.AUTO } }
    }
    private val server = FakePlaybackServer()
    private val memory = FakePlaybackMemoryRepository()
    private val log = mutableListOf<String>()
    private lateinit var plans: PlayPlans
    private lateinit var notices: NoticeBoard

    private val tracks = object : CurrentTracks {
        override var subtitle: Int? = 5
        override var match = TrackMatch(
            audio = mapOf(
                1 to track(supported = true, selected = true),
                2 to track(supported = true),
                3 to track(supported = false),
            ),
            subtitles = emptyMap(),
        )
        override val audio get() = ready.selectedAudio
        override val chosenAudio get() = ready.selectedAudio
        override val secondary: Int? = null

        override fun applyAudio(index: Int?) {
            log += "直接换音轨 $index"
        }

        override fun showSubtitle(index: Int?) = error("换播放方式时不换字幕")

        override fun closeSecondary() = error("换播放方式时不关字幕")
    }

    private val host = object : SourceSwitcher.Host {
        override suspend fun replacePlayer(
            choice: SourceChoice.Ready,
            audioIndex: Int?,
            subtitle: () -> Int?,
            secondary: () -> Int?,
        ) {
            stage.source = choice.source
            log +=
                "换成${if (stage.isServerStream) "转码" else "原文件"} 音轨 $audioIndex 字幕 ${subtitle()} 画质 " +
                "${plans.currentQuality}"
        }

        override suspend fun expireSession() {
            log += "登录失效"
        }
    }

    private fun track(supported: Boolean, selected: Boolean = false) =
        PlayerTrack(groupIndex = 0, PlayerTrack.Type.AUDIO, formatId = null, language = null, supported, selected)

    private fun TestScope.switcher(): SourceSwitcher {
        plans = PlayPlans(
            stage,
            backgroundScope,
            FakePlaybackSettingsRepository().forServers(),
            memory,
            RecentBandwidth { null },
            { null },
            { log += "记下不给转" },
        )
        plans.quality = StreamQuality.AUTO
        notices = NoticeBoard(backgroundScope) { it?.let { notice -> log += "提示 $notice" } }
        val choices =
            TrackChoices(memory, LocalSubtitles(folder.newFolder(), io = EmptyCoroutineContext), backgroundScope)
        val sources = SourceChooser(device, server, EmptyCoroutineContext)
        return SourceSwitcher(
            stage, backgroundScope, backgroundScope, memory, sources, plans, choices, notices, tracks, host,
        )
    }

    private fun TestScope.expect(vararg events: String) {
        runCurrent()
        assertEquals(events.toList(), log)
        log.clear()
    }

    /** 服务器先不回答，等返回的这个放行。 */
    private fun hold() = CompletableDeferred<Unit>().also { server.gate = it }

    private fun refuse(error: ServerError) {
        server.result = ServerResult.Failure(error)
    }

    // ---- 画质 ----

    @Test
    fun `画质没超过上限时不换播放器`() = runTest {
        device.reason = { _, _ -> null }
        val switcher = switcher()
        switcher.selectQuality(StreamQuality.P1080_20M)
        expect()
        assertEquals(StreamQuality.P1080_20M, ready.quality)
        assertTrue(plans.qualityPicked)
        assertNull(playing.qualityBeforeSwitch)
        assertFalse(switcher.isSwitching)
    }

    @Test
    fun `换画质时字幕在真正要换的那一刻才取`() = runTest {
        val gate = hold()
        val switcher = switcher()
        switcher.selectQuality(StreamQuality.P720_3M)
        expect()
        assertTrue(switcher.isSwitching)
        assertTrue(ready.isBuffering)
        tracks.subtitle = 6
        gate.complete(Unit)
        expect("换成转码 音轨 1 字幕 6 画质 P720_3M")
        assertFalse(switcher.isSwitching)
        assertEquals(TranscodeReason.QUALITY, ready.serverStream?.reason)
        // 换回原画时直接播放
        switcher.selectQuality(StreamQuality.AUTO)
        expect("换成原文件 音轨 1 字幕 6 画质 AUTO")
        assertNull(ready.serverStream)
    }

    @Test
    fun `服务器不肯转时退回真正在播的画质`() = runTest {
        val switcher = switcher()
        val gate = hold()
        switcher.selectQuality(StreamQuality.P1080_10M)
        runCurrent()
        // 上一次还没换好又换一次，也要退到最开始的
        switcher.selectQuality(StreamQuality.P720_3M)
        runCurrent()
        refuse(ServerError.TRANSCODE_NOT_ALLOWED)
        gate.complete(Unit)
        expect("提示 SWITCH_FAILED", "记下不给转")
        assertEquals(StreamQuality.AUTO, plans.quality)
        assertEquals(StreamQuality.AUTO, ready.quality)
        assertFalse(ready.transcodeAllowed || ready.isBuffering)
        assertEquals(ServerError.TRANSCODE_NOT_ALLOWED, ready.switchError)
        assertFalse(plans.canSwitchViaServer)
    }

    @Test
    fun `没换好又选回来就不换了`() = runTest {
        val gate = hold()
        val switcher = switcher()
        switcher.selectQuality(StreamQuality.P720_3M)
        runCurrent()
        switcher.selectQuality(StreamQuality.AUTO)
        gate.complete(Unit)
        expect()
        assertFalse(ready.isBuffering)
        assertEquals(StreamQuality.AUTO, ready.quality)
    }

    @Test
    fun `按网速降过的，没换成时退回降的那个`() = runTest {
        val switcher = switcher()
        playing.autoQuality = StreamQuality.P1080_10M
        refuse(ServerError.UNREACHABLE)
        switcher.selectQuality(StreamQuality.P720_3M)
        expect("提示 SWITCH_FAILED")
        assertEquals(StreamQuality.P1080_10M, playing.autoQuality)
        assertTrue(ready.autoQuality)
        // 只是断了网，之后还能请服务器转
        assertTrue(ready.transcodeAllowed)
    }

    @Test
    fun `改用软解后换画质没换成，这一集还放原文件，之前选的画质下一集接着用`() = runTest {
        val switcher = switcher()
        plans.quality = StreamQuality.P1080_10M
        playing.softwareFallback = true
        playing.ignoresQuality = true
        assertEquals(StreamQuality.AUTO, plans.currentQuality)
        refuse(ServerError.UNREACHABLE)
        switcher.selectQuality(StreamQuality.P720_3M)
        expect("提示 SWITCH_FAILED")
        assertEquals(StreamQuality.AUTO, ready.quality)
        assertTrue(playing.originalOnly)
        assertEquals(StreamQuality.P1080_10M, plans.quality)
    }

    // ---- 音轨 ----

    @Test
    fun `设备能解的音轨直接换，解不了的请服务器转`() = runTest {
        device.reason = { _, _ -> TranscodeReason.AUDIO }
        val switcher = switcher()
        switcher.selectAudio(2)
        expect("直接换音轨 2")
        switcher.selectAudio(3)
        expect("换成转码 音轨 3 字幕 5 画质 AUTO")
        // 服务器转的流里只有一条音轨，换哪条都要重新转
        switcher.selectAudio(2)
        expect("换成转码 音轨 2 字幕 5 画质 AUTO")
    }

    @Test
    fun `音轨没换好又选回正在播的，就不换了`() = runTest {
        device.reason = { _, _ -> TranscodeReason.AUDIO }
        stage.source = streamSource
        val gate = hold()
        val switcher = switcher()
        switcher.selectAudio(3)
        runCurrent()
        assertTrue(switcher.isSwitching)
        assertEquals(3, switcher.chosenAudio)
        switcher.selectAudio(1)
        assertEquals(ready.selectedAudio, switcher.chosenAudio)
        gate.complete(Unit)
        expect()
        assertFalse(switcher.isSwitching)
    }

    @Test
    fun `服务器拒绝过的不再请求`() = runTest {
        val switcher = switcher()
        playing.transcodeFailed(SourceChoice.Failed(ServerError.TRANSCODE_NOT_ALLOWED))
        switcher.selectAudio(3)
        expect()
        assertTrue(server.requests.isEmpty())
    }

    @Test
    fun `正在换音轨时，别的原因又要换播放器，用得上新选的音轨`() = runTest {
        device.reason = { _, _ -> TranscodeReason.AUDIO }
        val gate = hold()
        val switcher = switcher()
        assertNull(switcher.pendingAudio)
        switcher.selectAudio(3)
        runCurrent()
        assertEquals(3, switcher.pendingAudio)
        gate.complete(Unit)
        runCurrent()
        assertNull(switcher.pendingAudio)
    }

    @Test
    fun `正在换画质时又换音轨，两样一起换`() = runTest {
        val gate = hold()
        val switcher = switcher()
        switcher.selectQuality(StreamQuality.P720_3M)
        runCurrent()
        switcher.selectAudio(2)
        gate.complete(Unit)
        expect("换成转码 音轨 2 字幕 5 画质 P720_3M")
    }

    // ---- 解码方式 ----

    @Test
    fun `换好了解码方式才按剧记下`() = runTest {
        val switcher = switcher()
        playing.decodeFailure = DecodeFailure(video = true, audio = false)
        switcher.selectDecoding(VideoDecoding.SOFTWARE)
        assertTrue(memory.decodings.isEmpty())
        expect("换成原文件 音轨 1 字幕 5 画质 AUTO")
        // 换了方式，之前出过的错不算了
        assertNull(playing.decodeFailure)
        assertEquals(VideoDecoding.SOFTWARE, memory.videoDecoding(testSession, playing.group))
    }

    @Test
    fun `换不成时解码方式和之前出过的错都还原`() = runTest {
        val switcher = switcher()
        val failure = DecodeFailure(video = true, audio = false)
        playing.decodeFailure = failure
        playing.softwareFallback = true
        device.reason = { _, _ -> TranscodeReason.VIDEO }
        refuse(ServerError.UNREACHABLE)
        switcher.selectDecoding(VideoDecoding.SERVER)
        expect("提示 SWITCH_FAILED")
        assertEquals(VideoDecoding.AUTO, playing.videoDecoding)
        assertEquals(VideoDecoding.AUTO, ready.videoDecoding)
        assertEquals(failure, playing.decodeFailure)
        assertTrue(playing.softwareFallback)
        assertTrue(memory.decodings.isEmpty())
    }

    @Test
    fun `正在换解码方式时又换画质，解码方式不能丢`() = runTest {
        device.reason = { _, options -> TranscodeReason.VIDEO.takeIf { options.decoding == VideoDecoding.SERVER } }
        val gate = hold()
        val switcher = switcher()
        switcher.selectDecoding(VideoDecoding.SERVER)
        runCurrent()
        switcher.selectQuality(StreamQuality.P720_3M)
        gate.complete(Unit)
        expect("换成转码 音轨 1 字幕 5 画质 P720_3M")
        assertEquals(VideoDecoding.SERVER, memory.videoDecoding(testSession, playing.group))
    }

    // ---- 播不下去了 ----

    @Test
    fun `救场时又换了别的，换不成还是要走救场的下一步，只走一次`() = runTest {
        device.reason = { _, _ -> TranscodeReason.VIDEO }
        for (change in listOf<SourceSwitcher.() -> Unit>(
            { selectAudio(2) },
            { selectQuality(StreamQuality.P720_3M) },
            { switch(1) {} },
        )) {
            server.result = ServerResult.Success(streamSource)
            val gate = hold()
            val switcher = switcher()
            switcher.switch(1) { log += "救场失败 $it" }
            runCurrent()
            switcher.change()
            runCurrent()
            refuse(ServerError.UNREACHABLE)
            gate.complete(Unit)
            expect("救场失败 UNREACHABLE")
        }
    }

    @Test
    fun `正在换上刚下载的字幕时又换解码方式，字幕照样换上`() = runTest {
        device.reason = { _, _ -> TranscodeReason.VIDEO }
        val gate = hold()
        val switcher = switcher()
        switcher.switch(1, subtitle = { 9 }, onSuccess = { log += "字幕换上了" }, onFailure = { log += "字幕没换上" })
        runCurrent()
        switcher.selectDecoding(VideoDecoding.SERVER)
        runCurrent()
        gate.complete(Unit)
        expect("换成转码 音轨 1 字幕 9 画质 AUTO", "字幕换上了")

        refuse(ServerError.UNREACHABLE)
        switcher.switch(1, subtitle = { 9 }, onFailure = { log += "字幕没换上" })
        switcher.selectDecoding(VideoDecoding.AUTO)
        expect("提示 SWITCH_FAILED", "字幕没换上")
        assertEquals(VideoDecoding.SERVER, playing.videoDecoding)
    }

    @Test
    fun `连着换两次解码方式都没换成，退回最开始的`() = runTest {
        device.reason = { _, _ -> TranscodeReason.VIDEO }
        val gate = hold()
        val switcher = switcher()
        switcher.selectDecoding(VideoDecoding.SOFTWARE)
        runCurrent()
        switcher.selectDecoding(VideoDecoding.SERVER)
        runCurrent()
        refuse(ServerError.UNREACHABLE)
        gate.complete(Unit)
        runCurrent()
        assertEquals(VideoDecoding.AUTO, playing.videoDecoding)
        assertEquals(VideoDecoding.AUTO, ready.videoDecoding)

        // 换成了就记最后选的
        server.result = ServerResult.Success(streamSource)
        switcher.selectDecoding(VideoDecoding.SOFTWARE)
        switcher.selectDecoding(VideoDecoding.SERVER)
        runCurrent()
        assertEquals(VideoDecoding.SERVER, memory.videoDecoding(testSession, playing.group))
    }

    @Test
    fun `正在换解码方式时原来的画面又解码出错，没换成就退回原来的方式，再走救场的下一步`() = runTest {
        device.reason = { _, _ -> TranscodeReason.VIDEO }
        for (rescueFirst in listOf(true, false)) {
            server.result = ServerResult.Success(streamSource)
            val gate = hold()
            val switcher = switcher()
            val rescue = {
                playing.decodeFailure = DecodeFailure(video = true, audio = false)
                switcher.switch(1) {
                    assertEquals(VideoDecoding.AUTO, playing.videoDecoding)
                    playing.softwareFallback = true
                }
            }
            if (rescueFirst) rescue()
            switcher.selectDecoding(VideoDecoding.SERVER)
            if (!rescueFirst) rescue()
            runCurrent()
            refuse(ServerError.UNREACHABLE)
            gate.complete(Unit)
            runCurrent()
            assertTrue("改用软解不能被冲掉", playing.softwareFallback)
            assertEquals(VideoDecoding.AUTO, ready.videoDecoding)
            playing.softwareFallback = false
            playing.decodeFailure = null
        }
    }

    @Test
    fun `按账号权限自己判断转不了视频时，要服务器转的音轨还能选`() = runTest {
        device.reason = { _, _ -> TranscodeReason.VIDEO }
        device.reencodes = true
        val switcher = switcher()
        plans.useAccount(testSession.copy(permissions = PlaybackPermissions.ALL.copy(videoTranscoding = false)))
        switcher.switch(1) { log += "救场失败 $it" }
        expect("救场失败 TRANSCODE_NOT_ALLOWED")
        assertTrue(server.requests.isEmpty())
        assertEquals(ServerError.TRANSCODE_NOT_ALLOWED, playing.transcodeError)
        assertTrue(plans.canSwitchViaServer)
        device.reencodes = false
        switcher.selectAudio(3)
        expect("换成转码 音轨 3 字幕 5 画质 AUTO")
        // 转成了，之前的原因不再提
        assertNull(playing.transcodeError)
    }

    @Test
    fun `登录失效时退出，不当作换不成`() = runTest {
        refuse(ServerError.SESSION_EXPIRED)
        val switcher = switcher()
        switcher.selectQuality(StreamQuality.P720_3M)
        expect("登录失效")
    }

    @Test
    fun `不换了以后服务器才回答，不会再换`() = runTest {
        val gate = hold()
        val switcher = switcher()
        switcher.selectQuality(StreamQuality.P720_3M)
        runCurrent()
        switcher.cancel()
        gate.complete(Unit)
        expect()
        assertFalse(ready.isBuffering)
    }

    // ---- 重试 ----

    @Test
    fun `重试时该不该重新选播放方式`() = runTest {
        val switcher = switcher()
        assertFalse("直接播放，没出过别的错", switcher.retriesWithNewSource(interrupted = false))
        playing.decodeFailure = DecodeFailure(video = true, audio = false)
        assertTrue(switcher.retriesWithNewSource(interrupted = false))
        assertFalse("只是断了网", switcher.retriesWithNewSource(interrupted = true))
        stage.source = streamSource.copy(serverVideo = ServerVideo.HEVC)
        assertFalse(switcher.retriesWithNewSource(interrupted = true))
        plans.avoidHevc = true
        assertTrue("服务器编不出 HEVC", switcher.retriesWithNewSource(interrupted = true))
        stage.source = streamSource.copy(serverVideo = ServerVideo.H264)
        assertFalse(switcher.retriesWithNewSource(interrupted = true))
    }
}
