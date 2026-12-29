package io.github.gladtbam.koi.feature.settings.sync

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.data.sync.SettingsSide
import io.github.gladtbam.koi.core.data.sync.SettingsSync
import io.github.gladtbam.koi.core.data.sync.SyncStatus
import io.github.gladtbam.koi.core.data.sync.TurnOnResult
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.Session
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.runningFold
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** 刚按下的开关或“清除”进行到了哪里。 */
enum class SyncStep {
    IDLE,

    /** 正在读服务器上有没有设置。 */
    TURNING_ON,

    /** 服务器上有一份不一样的，等着选留哪一份。 */
    CHOOSING,
    NOT_TURNED_ON,
    CLEARING,
    CLEARED,
    NOT_CLEARED,
    ;

    val isBusy: Boolean get() = this == TURNING_ON || this == CLEARING
}

/**
 * [unreachable] 说明没开成、没清除成是因为连不上服务器。
 *
 * [canClear] 表示显示“清除服务器上的设置”。开过就一直显示到离开这一页：焦点可能就在这一行上，去掉焦点会丢；
 * 关掉同步后也还能接着清除。
 */
data class SettingsSyncUiState(
    val status: SyncStatus = SyncStatus.OFF,
    val step: SyncStep = SyncStep.IDLE,
    val unreachable: Boolean = false,
    val canClear: Boolean = false,
)

/** “账号”页里当前账号的设置同步开关。 */
@HiltViewModel
class SettingsSyncViewModel @Inject constructor(
    private val sessions: SessionRepository,
    private val settingsSync: SettingsSync,
) : ViewModel() {

    private data class Progress(val step: SyncStep, val unreachable: Boolean = false)

    /** [seen] 表示打开这一页以后开着过。 */
    private data class Shown(val status: SyncStatus = SyncStatus.OFF, val seen: Boolean = false)

    private val progress = MutableStateFlow(Progress(SyncStep.IDLE))

    @OptIn(ExperimentalCoroutinesApi::class)
    private val status = sessions.activeSession
        .map { it?.key }
        .distinctUntilChanged()
        .flatMapLatest { key ->
            if (key == null) return@flatMapLatest flowOf(Shown())
            settingsSync.status(key).runningFold(Shown()) { last, status ->
                Shown(status, last.seen || status != SyncStatus.OFF)
            }
        }

    val uiState: StateFlow<SettingsSyncUiState> =
        combine(status, progress) { (status, seen), (step, unreachable) ->
            SettingsSyncUiState(status, step, unreachable, seen)
        }
            .stateIn(viewModelScope, SharingStarted.Eagerly, SettingsSyncUiState())

    fun setEnabled(enabled: Boolean) {
        if (enabled) {
            turnOn(keep = null)
        } else {
            act { session ->
                settingsSync.turnOff(session.key)
                Progress(SyncStep.IDLE)
            }
        }
    }

    /** 选了留哪一份。 */
    fun choose(side: SettingsSide) = turnOn(side)

    /** 没选就关掉了：不开。 */
    fun cancelChoosing() {
        progress.compareAndSet(Progress(SyncStep.CHOOSING), Progress(SyncStep.IDLE))
    }

    fun clearServer() = act(SyncStep.CLEARING) { session ->
        when (val error = settingsSync.clearServer(session)) {
            null -> Progress(SyncStep.CLEARED)
            else -> Progress(SyncStep.NOT_CLEARED, unreachable = error == ServerError.UNREACHABLE)
        }
    }

    private fun turnOn(keep: SettingsSide?) = act(SyncStep.TURNING_ON) { session ->
        when (val result = settingsSync.turnOn(session, keep)) {
            TurnOnResult.Done -> Progress(SyncStep.IDLE)
            TurnOnResult.Choose -> Progress(SyncStep.CHOOSING)
            is TurnOnResult.Failed -> Progress(
                SyncStep.NOT_TURNED_ON,
                unreachable = result.error == ServerError.UNREACHABLE,
            )
        }
    }

    /** 一次只做一件，正在做的时候再按没有反应。 */
    private fun act(step: SyncStep = SyncStep.IDLE, action: suspend (Session) -> Progress) {
        if (progress.value.step.isBusy) return
        progress.value = Progress(step)
        viewModelScope.launch {
            progress.value = sessions.activeSession.first()?.let { action(it) } ?: Progress(SyncStep.IDLE)
        }
    }
}
