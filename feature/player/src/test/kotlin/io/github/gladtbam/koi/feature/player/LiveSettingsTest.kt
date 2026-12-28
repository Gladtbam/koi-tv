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
