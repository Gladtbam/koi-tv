package io.github.gladtbam.koi.player.engine

import androidx.media3.common.C
import androidx.media3.exoplayer.LoadingInfo
import androidx.media3.exoplayer.source.SequenceableLoader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SubtitleTolerantLoadersTest {
    /** 每次接着读往前走 [step]；[step] 为 0 时读不动（在等服务器，或者失败了）。读完后位置是 [C.TIME_END_OF_SOURCE]。 */
    private class FakeLoader(var next: Long, var step: Long = 0, val end: Long = Long.MAX_VALUE) : SequenceableLoader {
        private var allowed = true

        /** 播放器每次来问只能接着读一段。 */
        fun allowAgain() {
            allowed = true
        }

        override fun getBufferedPositionUs(): Long = next

        override fun getNextLoadPositionUs(): Long = if (next >= end) C.TIME_END_OF_SOURCE else next

        override fun continueLoading(loadingInfo: LoadingInfo): Boolean {
            if (!allowed || step == 0L) return false
            allowed = false
            next += step
            return true
        }

        override fun isLoading(): Boolean = true

        override fun reevaluateBuffer(positionUs: Long) = Unit
    }

    private val video = FakeLoader(next = 0, step = 10)
    private val audio = FakeLoader(next = 0, step = 10)
    private val subtitle = FakeLoader(next = 0)

    private fun merge(vararg loaders: Pair<FakeLoader, List<Int>>): SequenceableLoader =
        SubtitleTolerantLoaders().create(loaders.map { it.first }, loaders.map { it.second })

    private fun SequenceableLoader.load(playbackPosition: Long = 0): Boolean {
        listOf(video, audio, subtitle).forEach { it.allowAgain() }
        return continueLoading(LoadingInfo.Builder().setPlaybackPositionUs(playbackPosition).build())
    }

    private val videoTracks = listOf(C.TRACK_TYPE_VIDEO, C.TRACK_TYPE_AUDIO, C.TRACK_TYPE_TEXT)

    @Test
    fun `字幕一直没下载好时视频接着读`() {
        val merged = merge(video to videoTracks, subtitle to listOf(C.TRACK_TYPE_TEXT))

        repeat(3) { assertTrue(merged.load()) }

        assertEquals(30, video.next)
        // 报告的位置还是字幕的：缓冲满了也会回来读字幕
        assertEquals(0, merged.nextLoadPositionUs)
    }

    @Test
    fun `字幕追上视频后不再往前读`() {
        subtitle.step = 25
        val merged = merge(video to videoTracks, subtitle to listOf(C.TRACK_TYPE_TEXT))

        merged.load()
        assertEquals(25, subtitle.next)
        merged.load()
        assertEquals(20, video.next)
        assertEquals(25, subtitle.next)
    }

    @Test
    fun `视频读完后字幕接着读完`() {
        val shortVideo = FakeLoader(next = 10, step = 10, end = 10)
        subtitle.step = 5
        val merged = merge(shortVideo to videoTracks, subtitle to listOf(C.TRACK_TYPE_TEXT))

        assertTrue(merged.load())
        assertEquals(5, subtitle.next)
    }

    @Test
    fun `分开的视频和音频还是互相等`() {
        audio.step = 0
        val merged =
            merge(
                video to listOf(C.TRACK_TYPE_VIDEO),
                audio to listOf(C.TRACK_TYPE_AUDIO),
                subtitle to listOf(C.TRACK_TYPE_TEXT),
            )

        assertTrue(merged.load())
        assertFalse(merged.load())
        assertEquals(10, video.next)
    }

    @Test
    fun `已经播到的位置都要读，不管谁更靠前`() {
        audio.step = 0
        val merged =
            merge(
                video to listOf(C.TRACK_TYPE_VIDEO),
                audio to listOf(C.TRACK_TYPE_AUDIO),
                subtitle to listOf(C.TRACK_TYPE_TEXT),
            )
        video.next = 10

        assertTrue(merged.load(playbackPosition = 15))
        assertEquals(20, video.next)
    }
}
