package io.github.gladtbam.koi.feature.settings.controlbar

import io.github.gladtbam.koi.core.data.PlaybackSettings
import io.github.gladtbam.koi.core.model.ControlButton
import io.github.gladtbam.koi.core.testing.FakePlaybackSettingsRepository
import io.github.gladtbam.koi.core.testing.MainDispatcherRule
import io.github.gladtbam.koi.feature.settings.arrange.RowAction
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ControlBarViewModelTest {
    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val settings = FakePlaybackSettingsRepository(PlaybackSettings(autoPlayNext = false))
    private val viewModel by lazy { ControlBarViewModel(settings) }

    @Test
    fun `移动和收起马上存下，恢复默认不动别的设置`() = runTest {
        viewModel.onAction(ControlButton.SPEED, RowAction.MOVE_TOP)
        viewModel.onAction(ControlButton.SPEED, RowAction.MOVE_DOWN)
        viewModel.onAction(ControlButton.INFO, RowAction.TOGGLE)
        viewModel.setSeconds(0)
        runCurrent()
        val state = viewModel.uiState.value
        assertEquals(ControlButton.SPEED, state.layout.buttons[1])
        assertFalse(state.layout.isOnBar(ControlButton.INFO))
        assertEquals(0, state.seconds)

        viewModel.reset()
        runCurrent()
        assertEquals(ControlBarUiState(), viewModel.uiState.value)
        assertEquals(PlaybackSettings(autoPlayNext = false), settings.settings.first())
    }
}
