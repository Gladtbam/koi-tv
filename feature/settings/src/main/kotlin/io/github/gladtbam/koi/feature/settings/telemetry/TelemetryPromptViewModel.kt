package io.github.gladtbam.koi.feature.settings.telemetry

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.model.PendingCrash
import io.github.gladtbam.koi.core.model.Telemetry
import io.github.gladtbam.koi.core.model.TelemetryConsent
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** 打开 Koi 时要问用户的事。 */
sealed interface TelemetryPromptState {
    data object None : TelemetryPromptState

    /** 第一次打开：开不开错误报告。 */
    data object AskConsent : TelemetryPromptState

    /** 没开错误报告时崩溃过：这一份发不发。 */
    data class AskSendCrash(val crash: PendingCrash) : TelemetryPromptState
}

internal fun telemetryPromptState(
    available: Boolean,
    consent: TelemetryConsent,
    crash: PendingCrash?,
): TelemetryPromptState = when {
    !available -> TelemetryPromptState.None
    consent == TelemetryConsent.UNASKED -> TelemetryPromptState.AskConsent
    crash != null && consent != TelemetryConsent.ENABLED -> TelemetryPromptState.AskSendCrash(crash)
    else -> TelemetryPromptState.None
}

@HiltViewModel
class TelemetryPromptViewModel @Inject constructor(
    private val telemetry: Telemetry,
) : ViewModel() {

    val state: StateFlow<TelemetryPromptState> = combine(telemetry.consent, telemetry.pendingCrash) { consent, crash ->
        telemetryPromptState(telemetry.available, consent, crash)
    }.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        telemetryPromptState(telemetry.available, telemetry.consent.value, telemetry.pendingCrash.value),
    )

    /** 开启或不开启错误报告。开启时，之前记下的崩溃也一起发。 */
    fun setConsent(enabled: Boolean) = telemetry.setConsent(enabled)

    fun sendCrash() {
        viewModelScope.launch { telemetry.sendPendingCrash() }
    }

    fun discardCrash() = telemetry.discardPendingCrash()
}
