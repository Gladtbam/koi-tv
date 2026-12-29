package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.PlaybackIssueKind
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.testing.FakePlaybackSettingsRepository
import io.github.gladtbam.koi.player.engine.DecodeFailure
import io.github.gladtbam.koi.player.engine.DecodingAbility
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DecodeRescueTest {
    private val stage = stage()
    private val playing get() = stage.playing!!
    private val settings = FakePlaybackSettingsRepository()
    private val done = mutableListOf<String>()
    private var ability = CompletableDeferred(DecodingAbility.OK)
    private lateinit var notices: NoticeBoard

    /** 最近一次换播放方式失败时要做的。 */
    private var failSwitch: () -> Unit = {}

    private val host = object : DecodeRescue.Host {
        override var isServerStream = false
        override var softwareVideo = false
        override var switching = false
        override var canTranscodeVideo: Boolean? = true

        override fun currentAudio(): Int? = null

        override fun chosenAudio(): Int? = 1

        override suspend fun softwareDecoding(version: MediaVersion) = ability.await()

        override fun switchSource(audioIndex: Int?, onFailure: () -> Unit) {
            done += "换（音轨 $audioIndex，软解 ${playing.softwareFallback}）"
            failSwitch = onFailure
        }

        override fun showError(errorCode: Int) {
            done += "报错 $errorCode"
        }

        override fun report(kind: PlaybackIssueKind, errorCode: Int?, extra: Map<String, String>) {
            done += "报告 $kind"
        }
    }

    private fun TestScope.rescue(): DecodeRescue {
        notices = NoticeBoard(backgroundScope) { it?.let { notice -> done += "提示 $notice" } }
        return DecodeRescue(stage, this, this, settings, notices, host)
    }

    private val videoFailed = DecodeFailure(video = true, audio = false)
    private val audioFailed = DecodeFailure(video = false, audio = true)
    private val askedServer = listOf("报告 DECODE_FALLBACK", "换（音轨 1，软解 false）")
    private val triedSoftware = "换（音轨 null，软解 true）"

    @Test
    fun `先请服务器转码，请求不到再软解，还不行才报错`() = runTest {
        rescue().onFailure(videoFailed, 4003)
        assertEquals(askedServer, done)
        assertEquals(videoFailed, playing.decodeFailure)
        failSwitch()
        advanceUntilIdle()
        assertEquals(askedServer + triedSoftware, done)
        // 软解时不再当作设备解不了
        assertNull(playing.decodeFailure)
        failSwitch()
        assertEquals("报错 4003", done.last())
    }

    @Test
    fun `服务器不给转时直接软解，软解也出错就报错`() = runTest {
        playing.transcodeFailed(SourceChoice.Failed(ServerError.TRANSCODE_NOT_ALLOWED))
        val rescue = rescue()
        rescue.onFailure(videoFailed, 4003)
        advanceUntilIdle()
        assertEquals(listOf(triedSoftware), done)
        rescue.onFailure(videoFailed, 4004)
        advanceUntilIdle()
        assertEquals(listOf(triedSoftware, "报错 4004"), done)
    }

    @Test
    fun `只是音频解不了、或者 FFmpeg 也解不了时不软解`() = runTest {
        playing.transcodeFailed(SourceChoice.Failed(ServerError.TRANSCODE_NOT_ALLOWED))
        rescue().onFailure(audioFailed, 5001)
        ability = CompletableDeferred(DecodingAbility.UNSUPPORTED)
        rescue().onFailure(videoFailed, 4003)
        advanceUntilIdle()
        assertEquals(listOf("报错 5001", "报错 4003"), done)
    }

    @Test
    fun `服务器转出来的视频解不了时请它换一种编码，还不行就报错`() = runTest {
        host.isServerStream = true
        rescue().onFailure(audioFailed, 5001)
        assertEquals(listOf("报错 5001"), done)
        done.clear()
        rescue().onFailure(videoFailed, 4003)
        assertEquals(askedServer, done)
        assertEquals(videoFailed, playing.decodeFailure)
        rescue().onFailure(videoFailed, 4003)
        assertEquals(askedServer + "报错 4003", done)
    }

    @Test
    fun `正在换时不重复换`() = runTest {
        rescue().onFailure(videoFailed, 4003)
        host.switching = true
        rescue().onFailure(videoFailed, 4003)
        assertEquals(askedServer, done)
    }

    @Test
    fun `查能不能软解时换了集，不再管原来那一集`() = runTest {
        playing.transcodeFailed(SourceChoice.Failed(ServerError.TRANSCODE_NOT_ALLOWED))
        ability = CompletableDeferred<DecodingAbility>()
        val rescue = rescue()
        rescue.onFailure(videoFailed, 4003)
        testScheduler.runCurrent()
        stage.playing = playing(episode("e2"))
        ability.complete(DecodingAbility.OK)
        advanceUntilIdle()
        assertEquals(emptyList<String>(), done)
        ability = CompletableDeferred<DecodingAbility>()
        playing.transcodeFailed(SourceChoice.Failed(ServerError.TRANSCODE_NOT_ALLOWED))
        rescue.onFailure(videoFailed, 4003)
        rescue.cancel()
        ability.complete(DecodingAbility.OK)
        advanceUntilIdle()
        assertEquals(emptyList<String>(), done)
    }

    @Test
    fun `软解跟不上时改由服务器转码，换不成就接着在本机播，只提示一次`() = runTest {
        val rescue = rescue()
        rescue.onSoftwareTooSlow("hevc-1080")
        assertEquals(PlayerNotice.SLOW_DECODING_TRANSCODED, notices.whenStarted)
        assertTrue(playing.decodeFailure!!.tooSlow)
        assertEquals("换（音轨 1，软解 false）", done.last())
        failSwitch()
        assertNull(notices.whenStarted)
        assertNull(playing.decodeFailure)
        host.canTranscodeVideo = false
        rescue.onSoftwareTooSlow("hevc-1080")
        advanceUntilIdle()
        assertEquals(1, done.count { it == "提示 SLOW_DECODING" })
        assertEquals(setOf("hevc-1080"), settings.current.slowSoftwareDecoding)
    }

    @Test
    fun `软解跟不上、正在换成转码时原来的播放器又出错，没换成就报错`() = runTest {
        val rescue = rescue()
        rescue.onSoftwareTooSlow("hevc-1080")
        host.switching = true
        rescue.onFailure(videoFailed, 4003)
        assertTrue("报错 4003" !in done)
        failSwitch()
        advanceUntilIdle()
        assertEquals("报错 4003", done.last())

        // 之后再跟不上时，不再提上一次的错
        host.switching = false
        rescue.onSoftwareTooSlow("hevc-1080")
        failSwitch()
        advanceUntilIdle()
        assertEquals("提示 SLOW_DECODING", done.last())
    }
}
