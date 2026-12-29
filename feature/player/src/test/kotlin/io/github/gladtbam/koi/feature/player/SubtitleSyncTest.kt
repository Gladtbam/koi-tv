package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.data.AlignedSubtitle
import io.github.gladtbam.koi.core.data.PlaybackMemoryRepository
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.SubtitleTiming
import io.github.gladtbam.koi.core.testing.unused
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SubtitleSyncTest {
    private val saved = mutableListOf<String>()
    private val memory = object : PlaybackMemoryRepository by unused() {
        override suspend fun rememberSubtitleDelay(
            session: Session,
            itemId: String,
            versionId: String,
            delayMillis: Long,
        ) {
            saved += "字幕 $itemId $delayMillis"
        }

        override suspend fun rememberSubtitleDrift(session: Session, group: String, driftPpm: Int) {
            saved += "快慢 $driftPpm"
        }

        override suspend fun rememberAlignedSubtitle(
            session: Session,
            itemId: String,
            versionId: String,
            subtitle: String,
            aligned: AlignedSubtitle,
        ) {
            saved += "对齐 $itemId ${subtitle.substringBefore('|')} ${aligned.timing?.delayMillis}"
        }
    }
    private val stage = stage()

    private fun TestScope.sync() = SubtitleSync(stage, this, memory)

    @Test
    fun `字幕延迟马上生效，连着调只在停下来后存一次`() = runTest {
        val sync = sync()
        sync.update { it + 100 }
        advanceTimeBy(SubtitleSync.SAVE_DELAY_MS - 1)
        sync.update { it + 100 }
        assertEquals(200L, stage.ready?.subtitleTiming?.delayMillis)
        assertEquals(emptyList<String>(), saved)
        advanceUntilIdle()
        assertEquals(listOf("字幕 e1 200"), saved)
    }

    @Test
    fun `调完马上换了集，存的还是原来那一集的`() = runTest {
        sync().update { -500 }
        stage.playing = playing(episode("e2"))
        advanceUntilIdle()
        assertEquals(listOf("字幕 e1 -500"), saved)
    }

    @Test
    fun `字幕延迟不超过上限，到头以后不再存`() = runTest {
        val sync = sync()
        sync.update { 999_999 }
        advanceUntilIdle()
        sync.update { it + 100 }
        advanceUntilIdle()
        assertEquals(SubtitleSync.MAX_DELAY_MS, stage.ready?.subtitleTiming?.delayMillis)
        assertEquals(1, saved.size)
    }

    @Test
    fun `前后两处对准后算出快慢，按剧记下，再按一次取消`() = runTest {
        val sync = sync()
        sync.alignByHand(60_000)
        assertEquals(SubtitleAlignment.First(60_000), stage.ready?.subtitleAlignment)
        sync.update { 40_960 }
        sync.alignByHand(60_000 + 1_000_000)
        advanceUntilIdle()
        val timing = stage.ready!!.subtitleTiming
        assertEquals(40_959.0, timing.driftPpm.toDouble(), 2.0)
        assertEquals(SubtitleAlignment.None, stage.ready?.subtitleAlignment)
        assertEquals(setOf("快慢 ${timing.driftPpm}", "字幕 e1 ${timing.delayMillis}"), saved.toSet())

        sync.alignByHand(120_000)
        advanceUntilIdle()
        assertEquals(0, stage.ready?.subtitleTiming?.driftPpm)
        assertEquals(timing.delayMillis, stage.ready?.subtitleTiming?.delayMillis)
        assertTrue("快慢 0" in saved)
    }

    @Test
    fun `离第一处太近时改从这里算起，两处差不多时不校正`() = runTest {
        val sync = sync()
        sync.alignByHand(60_000)
        sync.alignByHand(120_000)
        assertEquals(SubtitleAlignment.First(120_000), stage.ready?.subtitleAlignment)
        sync.alignByHand(900_000)
        assertEquals(SubtitleAlignment.Same, stage.ready?.subtitleAlignment)
        sync.alignByHand(900_000)
        assertEquals(SubtitleAlignment.First(900_000), stage.ready?.subtitleAlignment)
        advanceUntilIdle()
        assertEquals(emptyList<String>(), saved)
    }

    @Test
    fun `对准一处后换了字幕，要重新对准`() = runTest {
        val sync = sync()
        sync.alignByHand(60_000)
        sync.onSubtitleChanged()
        assertEquals(SubtitleAlignment.None, stage.ready?.subtitleAlignment)
        sync.update { 40_960 }
        sync.alignByHand(60_000 + 1_000_000)
        assertEquals(SubtitleAlignment.First(1_060_000), stage.ready?.subtitleAlignment)
        assertEquals(0, stage.ready?.subtitleTiming?.driftPpm)
    }

    @Test
    fun `校正算出的延迟超过上限时，再调一下只变一点`() = runTest {
        val sync = sync()
        sync.update { -40_000 }
        sync.alignByHand(3_600_000)
        sync.update { -55_400 }
        sync.alignByHand(3_960_000)
        val start = stage.ready!!.subtitleTiming.delayMillis
        assertTrue("$start", start > SubtitleSync.MAX_DELAY_MS)
        sync.update { it - 100 }
        assertEquals(start - 100, stage.ready?.subtitleTiming?.delayMillis)
    }

    @Test
    fun `按片子里的字幕对齐只对那一条，换字幕时各用各的，换回来还在`() = runTest {
        val sync = sync()
        val version =
            mediaVersion(subtitles = listOf(subtitleTrack(3, "chi", external = true), subtitleTrack(1, "jpn")))
        stage.playing = playing(version = version)
        sync.update { 500 }
        show(3)
        sync.onSubtitleChanged()
        sync.align(SubtitleTiming(delayMillis = 2_300))
        advanceUntilIdle()
        assertEquals(2_300L, stage.ready?.subtitleTiming?.delayMillis)

        show(1)
        sync.onSubtitleChanged()
        assertEquals("片子里的字幕还按手动调的", 500L, stage.ready?.subtitleTiming?.delayMillis)

        show(3)
        sync.onSubtitleChanged()
        sync.update { it + 100 }
        advanceUntilIdle()
        assertEquals(2_400L, stage.ready?.subtitleTiming?.delayMillis)
        assertEquals(listOf("字幕 e1 500", "对齐 e1 3 2300", "对齐 e1 3 2400"), saved)
    }

    @Test
    fun `同时显示的第二条字幕不跟着第一条的对齐走，它自己对齐过的用自己的`() = runTest {
        val sync = sync()
        val external = subtitleTrack(3, "chi", external = true)
        val item = playing(version = mediaVersion(subtitles = listOf(external, subtitleTrack(1, "jpn"))))
        stage.playing = item
        show(3)
        sync.onSubtitleChanged()
        sync.onSecondaryChanging(1)
        sync.align(SubtitleTiming(delayMillis = 2_300))
        assertEquals(2_300L to 0L, item.subtitleTiming.delayMillis to item.subtitleTimings.second.delayMillis)

        // 两条互换
        show(1)
        sync.onSubtitleChanged()
        sync.onSecondaryChanging(3)
        assertEquals(0L to 2_300L, item.subtitleTiming.delayMillis to item.subtitleTimings.second.delayMillis)
        // 手动调的对都没单独对齐过的算
        sync.update { 500 }
        assertEquals(500L to 2_300L, item.subtitleTiming.delayMillis to item.subtitleTimings.second.delayMillis)
        sync.onSecondaryChanging(null)
        assertEquals(500L, item.subtitleTimings.second.delayMillis)
    }

    @Test
    fun `外挂字幕认文件名，删掉一条后别的顶上它的序号也不会用它的时间`() {
        val first = subtitleTrack(3, "chi", external = true).copy(fileName = "第1集.组A.ass")
        val second = subtitleTrack(4, "chi", external = true).copy(fileName = "第1集.组B.ass")
        val timings = SubtitleTimings(shown = first)
        timings.align(SubtitleTiming(delayMillis = 2_300))
        timings.show(second.copy(index = 3))
        assertEquals(0L, timings.current.delayMillis)
        timings.show(first.copy(index = 5))
        assertEquals(2_300L, timings.current.delayMillis)
        // 片子里的没有文件名，照旧认序号
        assertEquals("1|ass|jpn|null", subtitleTrack(1, "jpn").timingKey)
    }

    private fun show(subtitle: Int?) = stage.update { it.copy(selectedSubtitle = subtitle) }
}
