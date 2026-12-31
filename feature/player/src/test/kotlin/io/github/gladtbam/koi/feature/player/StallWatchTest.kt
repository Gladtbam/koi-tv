package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.model.PlayMethod
import io.github.gladtbam.koi.core.model.PlaybackSource
import io.github.gladtbam.koi.core.model.ServerVideo
import io.github.gladtbam.koi.core.model.StreamQuality
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StallWatchTest {
    private val stage =
        stage(PlayerUiState.Ready(item = episode("e1"), isBuffering = false, wantsToPlay = true)).apply {
            playing = playing(episode("e1"), mediaVersion().copy(bitrate = 8 * MBPS))
            source = PlaybackSource("http://server/film", emptyMap(), emptyList())
        }
    private var receiving: Long? = 1L * MBPS
    private var network: Long? = 90L * MBPS
    private var measured = 0

    private fun TestScope.watch() = StallWatch(
        stage,
        backgroundScope,
        receiving = { receiving },
        measureNetwork = {
            measured++
            network
        },
        now = { currentTime },
    ).also {
        it.start()
        runCurrent()
    }

    private fun TestScope.buffer(millis: Long) {
        stage.update { it.copy(isBuffering = true) }
        advanceTimeBy(millis + 1)
        runCurrent()
    }

    private fun TestScope.playFor(millis: Long) {
        stage.update { it.copy(isBuffering = false) }
        advanceTimeBy(millis)
        runCurrent()
    }

    @Test
    fun `网速够而影片收得慢，是服务器慢`() = runTest {
        watch()
        buffer(StallWatch.WAIT_MS)
        assertEquals(Stall(StallCause.SERVER, 8L * MBPS, 1L * MBPS, 90L * MBPS), stage.ready?.stall)
    }

    @Test
    fun `很快就缓冲好的不去量网速`() = runTest {
        watch()
        buffer(StallWatch.WAIT_MS - 1_000)
        playFor(60_000)
        assertEquals(0, measured)
        assertNull(stage.ready?.stall)
    }

    @Test
    fun `每次都不久、但一会儿就卡一下的也要说`() = runTest {
        watch()
        repeat(StallWatch.OFTEN - 1) {
            buffer(4_000)
            playFor(5_000)
        }
        assertEquals(0, measured)
        buffer(StallWatch.OFTEN_WAIT_MS)
        assertEquals(StallCause.SERVER, stage.ready?.stall?.cause)
    }

    @Test
    fun `隔得久的几次不算一会儿就卡一下`() = runTest {
        watch()
        repeat(5) {
            buffer(4_000)
            playFor(StallWatch.RECENT_MS)
        }
        assertEquals(0, measured)
    }

    @Test
    fun `刚找过原因的再卡住时不重新量，过久了才再量`() = runTest {
        watch()
        buffer(StallWatch.WAIT_MS)
        playFor(20_000)
        buffer(StallWatch.WAIT_MS)
        assertEquals(1, measured)
        assertEquals(StallCause.SERVER, stage.ready?.stall?.cause)
        playFor(StallWatch.VALID_MS)
        network = 2L * MBPS
        buffer(StallWatch.WAIT_MS)
        assertEquals(2, measured)
        assertEquals(StallCause.NETWORK, stage.ready?.stall?.cause)
    }

    @Test
    fun `暂停着、断网重连时不找原因`() = runTest {
        watch()
        stage.update { it.copy(wantsToPlay = false) }
        buffer(StallWatch.WAIT_MS)
        assertEquals(0, measured)
        receiving = null
        stage.update { it.copy(wantsToPlay = true) }
        buffer(StallWatch.WAIT_MS)
        assertEquals(0, measured)
    }

    @Test
    fun `转码时按选的画质算需要多少，慢了是转码跟不上`() = runTest {
        stage.source = stage.source?.copy(method = PlayMethod.TRANSCODE, serverVideo = ServerVideo.H264)
        stage.update { it.copy(quality = StreamQuality.P720_3M) }
        watch()
        buffer(StallWatch.WAIT_MS)
        assertEquals(Stall(StallCause.TRANSCODER, 3L * MBPS, 1L * MBPS, 90L * MBPS), stage.ready?.stall)
    }

    @Test
    fun `倍速播放时需要的也跟着多`() = runTest {
        stage.update { it.copy(playbackSpeed = 2f) }
        watch()
        buffer(StallWatch.WAIT_MS)
        assertEquals(16L * MBPS, stage.ready?.stall?.needed)
    }

    @Test
    fun `按三个速度判断原因`() {
        fun cause(needed: Long?, actual: Long, network: Long?) =
            Stall.judge(needed, actual, network, transcoding = false)?.cause
        // 两边分着用同一条线路，量到的和影片差不多快
        assertEquals(StallCause.NETWORK, cause(needed = 8, actual = 3, network = 4))
        // 网络有富余，但是加起来也不够放
        assertEquals(StallCause.NETWORK, cause(needed = 40, actual = 5, network = 20))
        assertEquals(StallCause.SERVER, cause(needed = 8, actual = 0, network = 9))
        assertEquals(StallCause.UNKNOWN, cause(needed = 8, actual = 1, network = null))
        // 平均够快，是这一段码率高
        assertNull(cause(needed = 8, actual = 8, network = 90))
        // 不知道码率：网络明显有富余才说是服务器
        assertEquals(StallCause.SERVER, cause(needed = null, actual = 1, network = 90))
        assertNull(cause(needed = null, actual = 5, network = 6))
    }

    private companion object {
        const val MBPS = 1_000_000
    }
}
