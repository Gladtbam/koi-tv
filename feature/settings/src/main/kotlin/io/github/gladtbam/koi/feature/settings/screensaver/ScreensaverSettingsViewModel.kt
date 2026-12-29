package io.github.gladtbam.koi.feature.settings.screensaver

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.HomeLayoutRepository
import io.github.gladtbam.koi.core.data.MediaLibraries
import io.github.gladtbam.koi.core.data.PlaybackSettingsRepository
import io.github.gladtbam.koi.core.data.ScreensaverSettings
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.model.ServerResult
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** 屏保能用的一个媒体库，[used] 为 false 时不放它的图。 */
internal data class ScreensaverLibrary(val id: String, val name: String, val used: Boolean)

internal data class ScreensaverSettingsUiState(
    val settings: ScreensaverSettings = ScreensaverSettings(),
    /** 正在读时为 null，读不到时是空的。 */
    val libraries: List<ScreensaverLibrary>? = null,
)

/** 设置里的“屏保”。用哪些媒体库的图按账号分，其余几项各账号共用。 */
@HiltViewModel
class ScreensaverSettingsViewModel @Inject constructor(
    private val sessions: SessionRepository,
    private val mediaLibraries: MediaLibraries,
    private val homeLayouts: HomeLayoutRepository,
    private val playbackSettings: PlaybackSettingsRepository,
) : ViewModel() {

    internal val uiState: StateFlow<ScreensaverSettingsUiState> =
        combine(playbackSettings.settings.map { it.screensaver }, libraries(), ::ScreensaverSettingsUiState)
            .stateIn(viewModelScope, SharingStarted.Eagerly, ScreensaverSettingsUiState())

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun libraries(): Flow<List<ScreensaverLibrary>?> =
        sessions.activeSession.filterNotNull().distinctUntilChangedBy { it.key }.flatMapLatest { session ->
            flow {
                emit(null)
                val all =
                    (mediaLibraries.get(session) as? ServerResult.Success)?.value.orEmpty()
                        .filter { it.type.hasBackdrops }
                emitAll(
                    homeLayouts.layout(session.key).map { layout ->
                        all.map { ScreensaverLibrary(it.id, it.name, it.id !in layout.screensaverExcluded) }
                    },
                )
            }
        }

    internal fun update(change: (ScreensaverSettings) -> ScreensaverSettings) {
        viewModelScope.launch { playbackSettings.update { it.copy(screensaver = change(it.screensaver)) } }
    }

    internal fun setLibraryUsed(id: String, used: Boolean) {
        viewModelScope.launch {
            val session = sessions.activeSession.first() ?: return@launch
            homeLayouts.update(session.key) {
                it.copy(screensaverExcluded = if (used) it.screensaverExcluded - id else it.screensaverExcluded + id)
            }
        }
    }
}
