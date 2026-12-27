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
        assertEquals(200L, stage.ready?.subtitleDelayMillis)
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
        assertEquals(LiveSettings.MAX_SUBTITLE_DELAY_MS, stage.ready?.subtitleDelayMillis)
        assertEquals(1, saved.size)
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
        live.setPlaybackSpeed(1.5f)
        advanceUntilIdle()
        assertTrue(settings.current.nightMode)
        assertEquals(1.5f, live.playbackSpeed)
        assertEquals(1.5f, stage.ready?.playbackSpeed)
        live.resetSpeed()
        assertEquals(1f, live.playbackSpeed)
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
