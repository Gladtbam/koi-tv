package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.data.PlaybackMemoryRepository
import io.github.gladtbam.koi.core.data.PlaybackSettings
import io.github.gladtbam.koi.core.model.PictureSize
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.SoundOutput
import io.github.gladtbam.koi.core.model.SoundOutputKind
import io.github.gladtbam.koi.core.model.StereoSide
import io.github.gladtbam.koi.core.testing.FakePlaybackSettingsRepository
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
class LiveSettingsTest {
    private val settings = FakePlaybackSettingsRepository()
    private val saved = mutableListOf<String>()
    private val memory = object : PlaybackMemoryRepository by unused() {
        override suspend fun rememberSubtitleDelay(session: Session, itemId: String, versionId: String, delayMillis: Long) {
            saved += "字幕 $itemId $delayMillis"
        }

        override suspend fun rememberSubtitleDrift(session: Session, group: String, driftPpm: Int) {
            saved += "快慢 $driftPpm"
        }

        override suspend fun rememberVolumeBoost(session: Session, group: String, db: Int) {
            saved += "音量 $db"
        }

        override suspend fun rememberStereoSide(session: Session, group: String, side: StereoSide) {
            saved += "声道 $side"
        }

        override suspend fun rememberPictureSize(session: Session, group: String, size: PictureSize) {
            saved += "画面 $size"
        }
    }
    private val stage = stage()

    private fun TestScope.live() =
        LiveSettings(stage, this, this, settings, memory, soundOutput = { SoundOutput(SoundOutputKind.SPEAKER) })

    @Test
    fun `字幕延迟马上生效，连着调只在停下来后存一次`() = runTest {
        val live = live()
        live.updateSubtitleDelay { it + 100 }
        advanceTimeBy(LiveSettings.DELAY_SAVE_DELAY_MS - 1)
        live.updateSubtitleDelay { it + 100 }
        assertEquals(200L, stage.ready?.subtitleTiming?.delayMillis)
        assertEquals(emptyList<String>(), saved)
        advanceUntilIdle()
        assertEquals(listOf("字幕 e1 200"), saved)
    }

    @Test
    fun `调完马上换了集，存的还是原来那一集的`() = runTest {
        live().updateSubtitleDelay { -500 }
        stage.playing = playing(episode("e2"))
        advanceUntilIdle()
        assertEquals(listOf("字幕 e1 -500"), saved)
    }

    @Test
    fun `字幕延迟不超过上限，到头以后不再存`() = runTest {
        val live = live()
        live.updateSubtitleDelay { 999_999 }
        advanceUntilIdle()
        live.updateSubtitleDelay { it + 100 }
        advanceUntilIdle()
        assertEquals(LiveSettings.MAX_SUBTITLE_DELAY_MS, stage.ready?.subtitleTiming?.delayMillis)
        assertEquals(1, saved.size)
    }

    @Test
    fun `前后两处对准后算出快慢，按剧记下，再按一次取消`() = runTest {
        val live = live()
        live.alignSubtitles(60_000)
        assertEquals(SubtitleAlignment.First(60_000), stage.ready?.subtitleAlignment)
        live.updateSubtitleDelay { 40_960 }
        live.alignSubtitles(60_000 + 1_000_000)
        advanceUntilIdle()
        val timing = stage.ready!!.subtitleTiming
        assertEquals(40_959.0, timing.driftPpm.toDouble(), 2.0)
        assertEquals(SubtitleAlignment.None, stage.ready?.subtitleAlignment)
        assertEquals(setOf("快慢 ${timing.driftPpm}", "字幕 e1 ${timing.delayMillis}"), saved.toSet())

        live.alignSubtitles(120_000)
        advanceUntilIdle()
        assertEquals(0, stage.ready?.subtitleTiming?.driftPpm)
        assertEquals(timing.delayMillis, stage.ready?.subtitleTiming?.delayMillis)
        assertTrue("快慢 0" in saved)
    }

    @Test
    fun `离第一处太近时改从这里算起，两处差不多时不校正`() = runTest {
        val live = live()
        live.alignSubtitles(60_000)
        live.alignSubtitles(120_000)
        assertEquals(SubtitleAlignment.First(120_000), stage.ready?.subtitleAlignment)
        live.alignSubtitles(900_000)
        assertEquals(SubtitleAlignment.Same, stage.ready?.subtitleAlignment)
        live.alignSubtitles(900_000)
        assertEquals(SubtitleAlignment.First(900_000), stage.ready?.subtitleAlignment)
        advanceUntilIdle()
        assertEquals(emptyList<String>(), saved)
    }

    @Test
    fun `对准一处后换了字幕，要重新对准`() = runTest {
        val live = live()
        live.alignSubtitles(60_000)
        live.forgetAlignment()
        assertEquals(SubtitleAlignment.None, stage.ready?.subtitleAlignment)
        live.updateSubtitleDelay { 40_960 }
        live.alignSubtitles(60_000 + 1_000_000)
        assertEquals(SubtitleAlignment.First(1_060_000), stage.ready?.subtitleAlignment)
        assertEquals(0, stage.ready?.subtitleTiming?.driftPpm)
    }

    @Test
    fun `校正算出的延迟超过上限时，再调一下只变一点`() = runTest {
        val live = live()
        live.updateSubtitleDelay { -40_000 }
        live.alignSubtitles(3_600_000)
        live.updateSubtitleDelay { -55_400 }
        live.alignSubtitles(3_960_000)
        val start = stage.ready!!.subtitleTiming.delayMillis
        assertTrue("$start", start > LiveSettings.MAX_SUBTITLE_DELAY_MS)
        live.updateSubtitleDelay { it - 100 }
        assertEquals(start - 100, stage.ready?.subtitleTiming?.delayMillis)
    }

    @Test
    fun `音量、声道、画面比例改了就按剧记下，没变时不记`() = runTest {
        val live = live()
        live.setVolumeBoost(6)
        live.setVolumeBoost(6)
        live.setStereoSide(StereoSide.LEFT)
        live.setPictureSize(PictureSize.ORIGINAL)
        live.setPictureSize(PictureSize.entries.last())
        advanceUntilIdle()
        assertEquals(listOf("音量 6", "声道 LEFT", "画面 ${PictureSize.entries.last()}"), saved)
        assertEquals(6, stage.ready?.volumeBoostDb)
        assertEquals(StereoSide.LEFT, stage.ready?.stereoSide)
    }

    @Test
    fun `夜间模式改的是设置，速度只在这次观看内有效`() = runTest {
        val live = live()
        live.setNightMode(true)
        live.setVolumeLeveling(true)
        live.setPlaybackSpeed(1.5f)
        advanceUntilIdle()
        assertTrue(settings.current.nightMode)
        assertTrue(settings.current.volumeLeveling)
        assertEquals(1.5f, live.playbackSpeed)
        assertEquals(1.5f, stage.ready?.playbackSpeed)
        live.resetSpeed()
        assertEquals(1f, live.playbackSpeed)
    }

    @Test
    fun `画面亮度马上变，也记进设置，不会超出范围`() = runTest {
        val live = live()
        live.setPictureBrightness(60)
        assertEquals(60, stage.ready?.pictureBrightnessPercent)
        live.setPictureBrightness(0)
        advanceUntilIdle()
        assertEquals(20, stage.ready?.pictureBrightnessPercent)
        assertEquals(20, settings.current.pictureBrightnessPercent)
    }

    @Test
    fun `音画同步还没存好时，别的设置变了也以调的为准`() = runTest {
        val live = live()
        live.updateAudioDelay { it + 50 }
        live.adjust(PlaybackSettings(nightMode = true).toAdjustments())
        val output = SoundOutput(SoundOutputKind.SPEAKER)
        assertEquals(50L, live.adjustments.audioDelays.of(output))
        assertTrue(stage.ready!!.nightMode)
        advanceUntilIdle()
        assertEquals(50L, settings.current.audioDelays.of(output))
    }
}
