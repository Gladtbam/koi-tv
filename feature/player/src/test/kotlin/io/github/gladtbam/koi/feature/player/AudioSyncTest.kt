package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.data.PlaybackSettings
import io.github.gladtbam.koi.core.model.AudioDelays
import io.github.gladtbam.koi.core.model.SoundOutput
import io.github.gladtbam.koi.core.model.SoundOutputKind
import io.github.gladtbam.koi.core.testing.FakePlaybackSettingsRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AudioSyncTest {
    private val tv = SoundOutput(SoundOutputKind.SPEAKER)
    private val bluetooth = SoundOutput(SoundOutputKind.BLUETOOTH, "Flip 5")
    private val settings = FakePlaybackSettingsRepository()

    /** 和播放页一样：改完的当作现在的。 */
    private var delays = AudioDelays()

    private fun TestScope.sync() = AudioSync(settings, this)

    private fun AudioSync.step(output: SoundOutput, millis: Long) {
        change(delays, output) { it + millis }?.let { delays = it }
    }

    @Test
    fun `调的只是正在用的设备`() = runTest {
        val sync = sync()
        sync.step(bluetooth, -50)
        sync.step(bluetooth, -50)
        assertEquals(-100, delays.of(bluetooth))
        assertEquals(0, delays.of(tv))
        advanceUntilIdle()
        assertEquals(mapOf("BLUETOOTH:Flip 5" to -100L), settings.current.audioDelayByOutput)
    }

    @Test
    fun `连着调时只在停下来后存一次，这期间以调的为准`() = runTest {
        val sync = sync()
        sync.step(tv, 50)
        advanceTimeBy(900)
        sync.step(tv, 50)
        advanceTimeBy(900)
        assertEquals(AudioDelays(), settings.current.audioDelays)
        // 这时别的设置变了，读到的还是旧的
        assertEquals(100, sync.current(settings.current.audioDelays).of(tv))
        advanceUntilIdle()
        assertEquals(100, settings.current.audioDelays.of(tv))
        assertEquals(settings.current.audioDelays, sync.current(settings.current.audioDelays))
    }

    @Test
    fun `还没存好就换了设备接着调，两个都存上`() = runTest {
        val sync = sync()
        sync.step(bluetooth, 200)
        sync.step(tv, -50)
        advanceUntilIdle()
        assertEquals(mapOf("BLUETOOTH:Flip 5" to 200L, "SPEAKER" to -50L), settings.current.audioDelayByOutput)
    }

    @Test
    fun `从前不分设备调的，没单独调过的设备接着用`() = runTest {
        settings.update { PlaybackSettings(audioDelayMillis = 150) }
        delays = settings.current.audioDelays
        assertEquals(150, delays.of(tv))
        val sync = sync()
        // 恢复成 0 也要记住，不然又变回 150
        sync.change(delays, tv) { 0 }?.let { delays = it }
        advanceUntilIdle()
        assertEquals(0, settings.current.audioDelays.of(tv))
        assertEquals(150, settings.current.audioDelays.of(bluetooth))
        assertEquals(150, settings.current.audioDelayMillis)
    }

    @Test
    fun `恢复成没调过的样子就不留着`() = runTest {
        val sync = sync()
        sync.step(tv, 50)
        advanceUntilIdle()
        sync.step(tv, -50)
        advanceUntilIdle()
        assertEquals(PlaybackSettings(), settings.current)
    }

    @Test
    fun `最多前后各 1 秒`() = runTest {
        val sync = sync()
        sync.step(tv, 5_000)
        assertEquals(1_000, delays.of(tv))
        assertNull(sync.change(delays, tv) { it + 50 })
        sync.step(tv, -9_000)
        assertEquals(-1_000, delays.of(tv))
    }
}
