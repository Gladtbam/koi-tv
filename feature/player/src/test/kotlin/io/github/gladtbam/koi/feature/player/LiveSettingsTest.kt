package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.data.PlaybackMemoryRepository
import io.github.gladtbam.koi.core.data.PlaybackSettings
import io.github.gladtbam.koi.core.model.NightSchedule
import io.github.gladtbam.koi.core.model.PictureSize
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.SoundOutput
import io.github.gladtbam.koi.core.model.SoundOutputKind
import io.github.gladtbam.koi.core.model.StereoSide
import io.github.gladtbam.koi.core.testing.FakePlaybackSettingsRepository
import io.github.gladtbam.koi.core.testing.unused
import io.github.gladtbam.koi.player.engine.SoundOutputChoice
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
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

    private var hour = 12
    private val night = NightTime(settings) { hour }
    private val nights = mutableListOf<Boolean>()

    private fun TestScope.live() = LiveSettings(
        stage,
        this,
        this,
        settings,
        memory,
        night,
        FakeSoundOutputs(SoundOutput(SoundOutputKind.SPEAKER)),
        onNightChanged = { nights += it },
    )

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
    fun `夜间模式、统一音量改的是设置`() = runTest {
        val live = live()
        live.setNightMode(true)
        live.setVolumeLeveling(true)
        advanceUntilIdle()
        assertTrue(settings.current.nightMode)
        assertTrue(settings.current.volumeLeveling)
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
        live.follow(PlaybackSettings(nightMode = true))
        val output = SoundOutput(SoundOutputKind.SPEAKER)
        assertEquals(50L, live.adjustments.audioDelays.of(output))
        assertTrue(stage.ready!!.nightMode)
        advanceUntilIdle()
        assertEquals(50L, settings.current.audioDelays.of(output))
    }

    @Test
    fun `到了夜里调暗画面、打开夜间模式，过了就换回平时的`() = runTest {
        settings.update { it.copy(nightSchedule = NightSchedule(enabled = true)) }
        val live = live()
        backgroundScope.launch { night.settings.collect(live::follow) }
        runCurrent()
        assertEquals(100 to false, live.pictureBrightnessPercent to live.adjustments.nightMode)

        hour = 23
        advanceTimeBy(NightTime.MINUTE_MS + 1)
        assertEquals(60 to true, live.pictureBrightnessPercent to live.adjustments.nightMode)
        assertEquals(60 to true, stage.ready?.let { it.pictureBrightnessPercent to it.nightAdjusted })

        hour = 7
        advanceTimeBy(NightTime.MINUTE_MS)
        assertEquals(100 to false, live.pictureBrightnessPercent to live.adjustments.nightMode)
        assertEquals(listOf(true, false), nights)
    }

    @Test
    fun `夜里手动改的只在这次有效，不改平时的设置`() = runTest {
        hour = 23
        settings.update { it.copy(nightSchedule = NightSchedule(enabled = true)) }
        val live = live()
        backgroundScope.launch { night.settings.collect(live::follow) }
        runCurrent()
        live.setPictureBrightness(80)
        live.setNightMode(false)
        advanceTimeBy(NightTime.MINUTE_MS * 2)
        assertEquals(80 to false, live.pictureBrightnessPercent to live.adjustments.nightMode)
        assertEquals(100 to false, settings.current.let { it.pictureBrightnessPercent to it.nightMode })
        // 一开始播放就是夜里，不提示
        assertEquals(emptyList<Boolean>(), nights)
    }

    @Test
    fun `刚过夜里那段时间就调亮度，画面不会变回原来的`() = runTest {
        hour = 23
        settings.update { it.copy(nightSchedule = NightSchedule(enabled = true)) }
        val live = live()
        backgroundScope.launch { night.settings.collect(live::follow) }
        runCurrent()
        live.setPictureBrightness(50)
        runCurrent()

        // 还没到下一次每分钟的检查
        hour = 7
        live.setPictureBrightness(70)
        live.setPictureBrightness(80)
        advanceTimeBy(NightTime.MINUTE_MS * 2)
        assertEquals(80, live.pictureBrightnessPercent)
        assertEquals(80 to false, stage.ready?.let { it.pictureBrightnessPercent to it.nightAdjusted })
        assertEquals(80, settings.current.pictureBrightnessPercent)
    }

    @Test
    fun `连着调亮度时，存得慢的旧值不会把画面变回去`() = runTest {
        val live = live()
        live.follow(PlaybackSettings())
        live.setPictureBrightness(90)
        live.setPictureBrightness(80)
        live.follow(PlaybackSettings(pictureBrightnessPercent = 90))
        assertEquals(80, stage.ready?.pictureBrightnessPercent)
    }
}

private class FakeSoundOutputs(output: SoundOutput) : SoundOutputChoice {
    override val current = MutableStateFlow(output)
    override val connected = MutableStateFlow(listOf(output))
    override val chosen = MutableStateFlow<SoundOutput?>(null)

    override fun choose(output: SoundOutput?) {
        chosen.value = output
    }
}
