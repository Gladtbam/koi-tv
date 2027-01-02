package io.github.gladtbam.koi.feature.settings.margins

import io.github.gladtbam.koi.core.data.PlaybackSettings
import io.github.gladtbam.koi.core.model.ScreenMargin
import io.github.gladtbam.koi.core.testing.FakePlaybackSettingsRepository
import io.github.gladtbam.koi.core.testing.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ScreenMarginsViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val settings = FakePlaybackSettingsRepository()
    private val viewModel by lazy { ScreenMarginsViewModel(settings) }

    private suspend fun percent() = settings.settings.first().screenMarginPercent

    @Test
    fun `每按一下动一点，到头就停，可以恢复默认`() = runTest {
        viewModel.change(1)
        runCurrent()
        assertEquals(PlaybackSettings().screenMarginPercent + 1, percent())
        repeat(20) { viewModel.change(1) }
        runCurrent()
        assertEquals(ScreenMargin.RANGE.last, percent())
        repeat(20) { viewModel.change(-1) }
        runCurrent()
        assertEquals(ScreenMargin.RANGE.first, percent())
        viewModel.reset()
        runCurrent()
        assertEquals(ScreenMargin.DEFAULT, percent())
    }
}
