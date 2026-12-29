package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.data.AlignedSubtitle
import io.github.gladtbam.koi.core.data.PlaybackMemoryRepository
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.SubtitleTiming
import io.github.gladtbam.koi.core.testing.unused
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SubtitleOffersTest {
    private val version =
        mediaVersion(subtitles = listOf(subtitleTrack(3, "chi", external = true), subtitleTrack(1, "jpn")))
    private val stage =
        stage(PlayerUiState.Ready(item = episode("e1"), selectedSubtitle = 3)).apply { playing = item("e1") }
    private var measured: SubtitleTiming? = SubtitleTiming(delayMillis = 1_000)
    private var measures = 0
    private var enabled = true
    private var position: Long? = 180_000
    private val saved = mutableListOf<Pair<String, AlignedSubtitle>>()
    private val drifts = mutableListOf<Int>()
    private val memory = object : PlaybackMemoryRepository by unused() {
        override suspend fun rememberAlignedSubtitle(
            session: Session,
            itemId: String,
            versionId: String,
            subtitle: String,
            aligned: AlignedSubtitle,
        ) {
            saved += subtitle to aligned
        }

        override suspend fun rememberSubtitleDrift(session: Session, group: String, driftPpm: Int) {
            drifts += driftPpm
        }

        override suspend fun rememberSubtitleDelay(
            session: Session,
            itemId: String,
            versionId: String,
            delayMillis: Long,
        ) = Unit
    }

    private fun TestScope.sync() = SubtitleSync(stage, backgroundScope, memory)

    private fun TestScope.offers(sync: SubtitleSync = sync()) = SubtitleOffers(
        stage,
        backgroundScope,
        sync,
        enabled = { enabled },
        measure = {
            measures++
            measured
        },
        positionMillis = { position },
    ).also { it.start() }

    private fun item(id: String) =
        playing(episode(id), version).also { it.subtitleTimings.show(version.subtitleTracks.first()) }

    private val offer get() = stage.ready?.subtitleOffer

    @Test
    fun `对不上时提示，过一会儿收起，按了确认就调好`() = runTest {
        val offers = offers()
        advanceTimeBy(SubtitleOffers.CHECK_MS + 1)
        assertEquals(SubtitleOffer(SubtitleTiming(1_000), laterMillis = 1_000), offer)
        offers.expire()
        assertNull(offer)

        advanceTimeBy(SubtitleOffers.LATE_CHECK_MS)
        assertEquals(1_000L, offer?.laterMillis)
        offers.accept()
        assertNull(offer)
        assertEquals(1_000L, stage.ready?.subtitleTiming?.delayMillis)
        advanceTimeBy(SubtitleOffers.LATE_CHECK_MS * 3)
        assertNull("已经对上了", offer)
    }

    @Test
    fun `差得很少、看不出来时不提示`() = runTest {
        offers()
        measured = SubtitleTiming(delayMillis = 300)
        advanceTimeBy(SubtitleOffers.CHECK_MS + 1)
        assertNull(offer)
        measured = null
        advanceTimeBy(SubtitleOffers.LATE_CHECK_MS * 3)
        assertNull(offer)
    }

    @Test
    fun `返回键收起后这一集不再提，换一集再看`() = runTest {
        val offers = offers()
        advanceTimeBy(SubtitleOffers.CHECK_MS + 1)
        offers.dismiss()
        val before = measures
        advanceTimeBy(SubtitleOffers.LATE_CHECK_MS * 5)
        assertNull(offer)
        assertEquals("不用提时也不用算", before, measures)
        stage.playing = item("e2")
        advanceTimeBy(SubtitleOffers.LATE_CHECK_MS)
        assertEquals(1_000L, offer?.laterMillis)
    }

    @Test
    fun `提示还没人看到时不收起，也不算一次`() = runTest {
        offers()
        advanceTimeBy(SubtitleOffers.LATE_CHECK_MS * 5)
        assertEquals(1_000L, offer?.laterMillis)
        assertEquals(SubtitleOffers.MAX_OFFERS - 1, stage.playing!!.subtitleOffersLeft)
    }

    @Test
    fun `不要对齐的字幕下次播放也不提，用现在的时间`() = runTest {
        val offers = offers()
        advanceTimeBy(SubtitleOffers.CHECK_MS + 1)
        offers.dismiss()
        runCurrent()
        val (key, kept) = saved.single()
        assertEquals(AlignedSubtitle(timing = null, settled = true), kept)

        val before = measures
        stage.playing = playing(episode("e1"), version, SubtitleTimings(aligned = mapOf(key to kept)))
        stage.playing!!.subtitleTimings.show(version.subtitleTracks.first())
        advanceTimeBy(SubtitleOffers.LATE_CHECK_MS * 5)
        assertNull(offer)
        assertEquals(before, measures)
    }

    @Test
    fun `不要对齐以后再校正越播越偏，仍然按剧记住`() = runTest {
        val sync = sync()
        val offers = offers(sync)
        advanceTimeBy(SubtitleOffers.CHECK_MS + 1)
        offers.dismiss()
        sync.alignByHand(60_000)
        sync.update { 1_000 }
        sync.alignByHand(1_060_000)
        runCurrent()
        assertEquals(listOf(999), drifts)
        assertEquals("别的字幕也一起", stage.ready?.subtitleTiming, stage.playing!!.subtitleTimings.shared)
    }

    @Test
    fun `正在提示时自己对准了一处，提示收起`() = runTest {
        val sync = sync()
        offers(sync)
        advanceTimeBy(SubtitleOffers.CHECK_MS + 1)
        sync.alignByHand(60_000)
        assertNull(offer)
    }

    @Test
    fun `上次手动调过时间的不提，按提示对齐过的接着看`() = runTest {
        offers()
        val track = version.subtitleTracks.first()
        stage.playing = playing(episode("e1"), version, SubtitleTimings(shared = SubtitleTiming(300)))
            .also { it.subtitleTimings.show(track) }
        advanceTimeBy(SubtitleOffers.LATE_CHECK_MS * 3)
        assertNull(offer)
        val timings = SubtitleTimings().apply {
            show(track)
            align(SubtitleTiming(5_000))
        }
        stage.playing = playing(episode("e1"), version, timings)
        advanceTimeBy(SubtitleOffers.LATE_CHECK_MS)
        assertEquals(-4_000L, offer?.laterMillis)
    }

    @Test
    fun `没人理时最多提几次`() = runTest {
        val offers = offers()
        var shown = 0
        repeat(SubtitleOffers.MAX_OFFERS + 3) {
            advanceTimeBy(SubtitleOffers.LATE_CHECK_MS)
            offers.expire()
            shown = SubtitleOffers.MAX_OFFERS - stage.playing!!.subtitleOffersLeft
        }
        assertEquals(SubtitleOffers.MAX_OFFERS, shown)
        assertNull(offer)
    }

    @Test
    fun `自己调过字幕时间就不提示`() = runTest {
        val sync = sync()
        offers(sync)
        sync.update { 200 }
        advanceTimeBy(SubtitleOffers.LATE_CHECK_MS * 3)
        assertEquals(0, measures)
    }

    @Test
    fun `正在提示时自己调了时间，提示马上收起`() = runTest {
        val sync = sync()
        offers(sync)
        advanceTimeBy(SubtitleOffers.CHECK_MS + 1)
        sync.update { it + 100 }
        assertNull(offer)
    }

    @Test
    fun `关掉设置、暂停着、看的是片子里的字幕、同时显示两条时都不看`() = runTest {
        offers()
        fun nothing(why: String) {
            advanceTimeBy(SubtitleOffers.LATE_CHECK_MS)
            assertEquals(why, 0, measures)
        }
        enabled = false
        nothing("设置关着")
        enabled = true
        position = null
        nothing("没在播")
        position = 0
        stage.update { it.copy(selectedSubtitle = 1) }
        nothing("片子里的字幕")
    }

    @Test
    fun `同时显示两条字幕时也提，只对齐第一条`() = runTest {
        measured = SubtitleTiming(delayMillis = 2_000)
        stage.update { it.copy(selectedSecondarySubtitle = 1) }
        offers()
        advanceTimeBy(SubtitleOffers.CHECK_MS + 1)
        assertEquals(2_000L, offer?.laterMillis)
    }

    @Test
    fun `越播越偏的字幕按播到的地方算差多少`() = runTest {
        measured = SubtitleTiming(delayMillis = 0, driftPpm = 1_000)
        position = 3_600_000
        offers()
        advanceTimeBy(SubtitleOffers.CHECK_MS + 1)
        assertEquals(3_600L, offer?.laterMillis)
    }
}
