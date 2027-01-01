package io.github.gladtbam.koi.feature.settings.controlbar

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.PlaybackSettings
import io.github.gladtbam.koi.core.data.PlaybackSettingsRepository
import io.github.gladtbam.koi.core.model.ControlBarLayout
import io.github.gladtbam.koi.core.model.ControlButton
import io.github.gladtbam.koi.feature.settings.arrange.RowAction
import io.github.gladtbam.koi.feature.settings.arrange.target
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

internal data class ControlBarUiState(
    val layout: ControlBarLayout = ControlBarLayout(),
    val seconds: Int = PlaybackSettings().controlBarSeconds,
)

/** 设置里的“控制栏”：右侧放哪些按钮、按什么顺序，停留多久。改了马上存下。 */
@HiltViewModel
class ControlBarViewModel @Inject constructor(private val settings: PlaybackSettingsRepository) : ViewModel() {

    internal val uiState: StateFlow<ControlBarUiState> =
        settings.settings.map { ControlBarUiState(it.controlBar, it.controlBarSeconds) }
            .stateIn(viewModelScope, SharingStarted.Eagerly, ControlBarUiState())

    internal fun setSeconds(seconds: Int) = update { it.copy(controlBarSeconds = seconds) }

    internal fun onAction(button: ControlButton, action: RowAction) = update { stored ->
        val layout = stored.controlBar
        val target = action.target(layout.buttons.indexOf(button))
        stored.copy(
            controlBar = if (target != null) {
                layout.withMoved(button, target)
            } else {
                layout.withOnBar(button, !layout.isOnBar(button))
            },
        )
    }

    internal fun reset() = update {
        val default = PlaybackSettings()
        it.copy(controlBar = default.controlBar, controlBarSeconds = default.controlBarSeconds)
    }

    private fun update(change: (PlaybackSettings) -> PlaybackSettings) {
        viewModelScope.launch { settings.update(change) }
    }
}
