package io.github.gladtbam.koi.player.engine

import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.Log
import androidx.media3.common.util.StuckPlayerException
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.SinglePeriodTimeline
import androidx.media3.exoplayer.source.TrackGroupArray
import androidx.media3.exoplayer.upstream.Allocation
import androidx.media3.exoplayer.upstream.DefaultAllocator
import io.github.gladtbam.koi.core.model.BufferSize
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class KoiLoadControlTest {

    /** 占满时 Media3 会写日志，单元测试里没有 Android 的日志。 */
    @Before
    fun silence() = Log.setLogLevel(Log.LOG_LEVEL_OFF)

    @After
    fun restore() = Log.setLogLevel(Log.LOG_LEVEL_ALL)

    private val player = PlayerId("test")
    private val timeline = SinglePeriodTimeline(3_600 * C.MICROS_PER_SECOND, true, false, false, null, MediaItem.EMPTY)

    /**
     * 每秒的视频占一块内存、音频排在同一秒视频后面 [apart] 秒处的片子。平时缓冲 [target] 块，最多 [limit] 块。
     */
    private inner class Film(private val apart: Int, target: Int, limit: Int) {
        private val allocator = DefaultAllocator(true, BLOCK)
        private val control = KoiLoadControl(target * BLOCK, limit * BLOCK, allocator = allocator).apply {
            onPrepared(player)
            onTracksSelected(parameters(0), TrackGroupArray.EMPTY, emptyArray())
        }
        private val blocks = control.getAllocator(player)
        private val video = ArrayDeque<Allocation>()
        private var read = 0
        private var now = 0

        var most = 0
            private set

        /** 音频和视频都读到了的才能放。 */
        private val ahead get() = (read - apart).coerceAtLeast(now) - now

        private fun parameters(ahead: Int) = LoadControl.Parameters(
            player, timeline, MediaSource.MediaPeriodId(timeline.getUidOfPeriod(0)), now * C.MICROS_PER_SECOND,
            ahead * C.MICROS_PER_SECOND,
            1f, true, false, C.TIME_UNSET, C.TIME_UNSET,
        )

        /** 播 [seconds] 秒，停住时返回停在第几秒。 */
        fun play(seconds: Int): Int? {
            while (now < seconds) {
                while (control.shouldContinueLoading(parameters(ahead))) {
                    video += blocks.allocate()
                    read++
                    most = maxOf(most, video.size)
                }
                if (ahead == 0) return now
                now++
                blocks.release(video.removeFirst())
            }
            return null
        }
    }

    @Test
    fun `音频和视频排在一起时，占满了就不再读`() {
        val film = Film(apart = 0, target = 20, limit = 40)
        assertNull(film.play(300))
        assertEquals(20, film.most)
    }

    @Test
    fun `音频离得很远时，占满了也读到够放为止`() {
        val film = Film(apart = 30, target = 20, limit = 40)
        assertNull(film.play(300))
        assertEquals(32, film.most)
    }

    @Test
    fun `离得再远也不超过上限`() {
        val film = Film(apart = 60, target = 20, limit = 40)
        assertEquals(0, film.play(300))
        assertEquals(40, film.most)
    }

    @Test
    fun `占满了还没有能放的，换成服务器重新封装的`() {
        fun stuck(type: Int) = ExoPlaybackException.createForUnexpected(
            StuckPlayerException(type, 4_000),
            PlaybackException.ERROR_CODE_FAILED_RUNTIME_CHECK,
        ).decodeFailure()
        assertEquals(
            DecodeFailure(video = false, audio = false),
            stuck(StuckPlayerException.STUCK_BUFFERING_NOT_LOADING),
        )
        assertNull(stuck(StuckPlayerException.STUCK_PLAYING_NO_PROGRESS))
        assertNull(
            ExoPlaybackException.createForUnexpected(
                IllegalStateException(),
                PlaybackException.ERROR_CODE_FAILED_RUNTIME_CHECK,
            ).decodeFailure(),
        )
    }

    @Test
    fun `多占的不超过一半的内存，内存小的盒子不多占`() {
        assertEquals(96, DeviceTier.LOW.overflowMegabytes(BufferSize.AUTO, 192))
        assertEquals(32, DeviceTier.LOW.overflowMegabytes(BufferSize.AUTO, 96))
        for (tier in DeviceTier.entries) {
            for (memoryClass in listOf(48, 64, 96, 128, 192, 256, 384, 512)) {
                for (size in BufferSize.entries) {
                    val most = tier.overflowMegabytes(size, memoryClass)
                    assertTrue(most >= tier.totalBufferMegabytes(size, memoryClass))
                    // 分块下载和留着的字体也要占一些，应用自己至少还要 16 MB，见 ParallelReaderTest
                    val others = ParallelLimits.of(tier, memoryClass).maxBytes + PlaybackFonts.maxKeptBytes(memoryClass)
                    val rest = memoryClass - most - others / MIB
                    assertTrue("$tier $size $memoryClass: $rest MB", rest >= (if (memoryClass <= 64) 16 else 32))
                }
            }
        }
    }

    private companion object {
        const val BLOCK = 1024
        const val MIB = 1024 * 1024
    }
}
