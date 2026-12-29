package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.model.MediaSegment
import io.github.gladtbam.koi.core.model.PlaybackRequest
import io.github.gladtbam.koi.core.model.RepeatedSound
import io.github.gladtbam.koi.core.model.SegmentType
import io.github.gladtbam.koi.core.model.SkipMode
import io.github.gladtbam.koi.core.model.SkipPreferences
import io.github.gladtbam.koi.player.engine.EpisodeSound
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SegmentSkippingTest {
    private val stage = stage()
    private val done = mutableListOf<String>()
    private var position: Long? = 60_000
    private var duration: Long? = 1_400_000
    private var mayAutoSkip = true

    /** 有没有接着放的。 */
    private var hasNext = true

    private val host = object : SegmentSkipping.Host {
        override val positionMillis get() = position
        override val durationMillis get() = duration
        override val mayAutoSkip get() = this@SegmentSkippingTest.mayAutoSkip

        override fun seekTo(positionMillis: Long) {
            done += "跳到 $positionMillis"
        }

        override fun skippedToEnd(otherwise: () -> Unit, onSwitched: () -> Unit) {
            if (hasNext) {
                done += "下一集"
                onSwitched()
            } else {
                otherwise()
            }
        }

        override fun undoSkip(request: PlaybackRequest) {
            done +=
                "换回 ${request.itemId} ${request.mediaSourceId} ${request.startPositionMillis} ${request.exactPosition}"
        }

        override fun onWrongSound(playing: PlayingItem, sound: RepeatedSound) {
            done += "${playing.id} 认错了 ${sound.frames.first()}"
        }
    }

    private val intro = MediaSegment(SegmentType.INTRO, 60_000, 150_000)
    private val outro = MediaSegment(SegmentType.OUTRO, 1_300_000, 1_398_000)

    private fun TestScope.skipping() = SegmentSkipping(stage, backgroundScope, host)

    @Test
    fun `跳过片头是跳到它结束的地方，手动跳的不提示撤销`() = runTest {
        skipping().skip(intro)
        assertEquals(listOf("跳到 150000"), done)
        assertNull(stage.ready?.autoSkipped)
    }

    @Test
    fun `片段一直到片尾时播下一集，没有下一集就跳到片尾`() = runTest {
        val skipping = skipping()
        skipping.skip(outro)
        hasNext = false
        skipping.skip(outro)
        assertEquals(listOf("下一集", "跳到 1400000"), done)
    }

    @Test
    fun `听出来的片段没确认过时不自动跳，按提示跳过后算确认`() = runTest {
        val sound = RepeatedSound(IntArray(160) { it + 1 })
        val episode = HeardEpisode(EpisodeSound(1_400_000) {})
        episode.segments[intro] = sound
        stage.playing!!.heard = episode
        val skipping = skipping()
        assertFalse(skipping.autoSkip(intro))
        assertTrue(done.isEmpty())
        skipping.skip(intro)
        assertEquals(setOf(sound), episode.result("e1").skipped)
        episode.segments[intro] = sound.confirm()
        assertTrue(skipping.autoSkip(intro))
    }

    @Test
    fun `撤销了听出来的，以后不再自动跳；服务器标的、不记录的播放不管`() = runTest {
        val skipping = skipping()
        skipping.autoSkip(intro)
        skipping.undo()
        assertEquals(listOf("跳到 150000", "跳到 60000"), done)
        val episode = HeardEpisode(EpisodeSound(1_400_000) {})
        episode.segments[intro] = RepeatedSound(IntArray(160) { it + 7 }, confirmed = true)
        stage.playing!!.heard = episode
        done.clear()
        skipping.autoSkip(intro)
        skipping.undo()
        assertEquals(listOf("跳到 150000", "e1 认错了 7", "跳到 60000"), done)
        assertFalse("这一集里倒回去再播到也不跳", skipping.autoSkip(intro))
        done.clear()
        val unrecorded = HeardEpisode(EpisodeSound(1_400_000) {})
        unrecorded.segments += episode.segments
        stage.playing!!.heard = unrecorded
        stage.update { it.copy(recorded = false) }
        skipping.autoSkip(intro)
        skipping.undo()
        assertEquals(listOf("跳到 150000", "跳到 60000"), done)
        assertFalse(skipping.autoSkip(intro))
    }

    @Test
    fun `没播到片段里时不自动跳，不会跳回前面去`() = runTest {
        position = 1_200_000
        assertFalse(skipping().autoSkip(intro))
        position = 10_000
        assertFalse(skipping().autoSkip(intro))
        assertTrue(done.isEmpty())
        // 声音交给音频输出比画面早一点
        position = 57_000
        assertTrue(skipping().autoSkip(intro))
    }

    @Test
    fun `还不知道片长时只跳到片段结束`() = runTest {
        duration = null
        skipping().skip(outro)
        assertEquals(listOf("跳到 1398000"), done)
    }

    @Test
    fun `紧接着的片段设成自动跳过时一起跳`() = runTest {
        val preview = MediaSegment(SegmentType.PREVIEW, 151_000, 170_000)
        stage.update {
            it.copy(skipSegments = listOf(intro, preview), skipPreferences = SkipPreferences(preview = SkipMode.AUTO))
        }
        skipping().skip(intro)
        assertEquals(listOf("跳到 170000"), done)
    }

    @Test
    fun `自动跳过后可以撤销，过一会儿不再提示`() = runTest {
        val skipping = skipping()
        assertTrue(skipping.autoSkip(intro))
        assertEquals(60_000L, stage.ready?.autoSkipped?.positionMillis)
        skipping.undo()
        assertEquals(listOf("跳到 150000", "跳到 60000"), done)
        assertNull(stage.ready?.autoSkipped)
        skipping.autoSkip(intro)
        advanceTimeBy(NoticeBoard.LONG_NOTICE_MS + 1)
        assertNull(stage.ready?.autoSkipped)
        // 已经不提示了，撤销不起作用
        done.clear()
        skipping.undo()
        assertEquals(emptyList<String>(), done)
    }

    @Test
    fun `自动跳过片尾换了集，下一集开始播放时再提示，撤销就换回来`() = runTest {
        position = 1_300_000
        val skipping = skipping()
        skipping.autoSkip(outro)
        // 加载下一集
        val undo = stage.ready?.autoSkipped
        stage.playing = playing(episode("e2"))
        stage.show(PlayerUiState.Ready(item = episode("e2")))
        skipping.onStarted()
        assertEquals(undo, stage.ready?.autoSkipped)
        skipping.undo()
        assertEquals("换回 e1 v 1300000 true", done.last())
    }

    @Test
    fun `又加载了别的，不再提示上一次的自动跳过`() = runTest {
        val skipping = skipping()
        skipping.autoSkip(outro)
        skipping.onLoading()
        stage.show(PlayerUiState.Ready(item = episode("e3")))
        skipping.onStarted()
        assertNull(stage.ready?.autoSkipped)
    }

    @Test
    fun `跟着一起看的组、马上要换走、没有播放器时不自动跳，也不提示撤销`() = runTest {
        val skipping = skipping()
        mayAutoSkip = false
        assertFalse(skipping.autoSkip(intro))
        assertNull(stage.ready?.autoSkipped)
        mayAutoSkip = true
        position = null
        assertFalse(skipping.autoSkip(intro))
        skipping.skip(intro)
        assertEquals(emptyList<String>(), done)
    }
}
