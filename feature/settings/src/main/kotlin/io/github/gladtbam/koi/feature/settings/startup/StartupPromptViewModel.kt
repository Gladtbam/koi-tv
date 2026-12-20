package io.github.gladtbam.koi.feature.settings.startup

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.FirstRunNotice
import io.github.gladtbam.koi.core.model.PendingCrash
import io.github.gladtbam.koi.core.model.Telemetry
import io.github.gladtbam.koi.core.model.TelemetryConsent
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** 打开 Koi 时要告诉或问用户的事。 */
sealed interface StartupPromptState {
    data object None : StartupPromptState

    /**
     * 说明页：Koi 存什么、连哪里，隐私政策和使用条款在哪里看，不要求同意。
     * [errorReportsAvailable] 为 true 时页上带“发送错误报告”的开关，默认关。
     */
    data class Notice(val errorReportsAvailable: Boolean) : StartupPromptState

    /** 没开错误报告时崩溃过：这一份发不发。 */
    data class SendCrash(val crash: PendingCrash) : StartupPromptState
}

internal fun startupPromptState(
    noticeAcknowledged: Boolean,
    errorReportsAvailable: Boolean,
    consent: TelemetryConsent,
    crash: PendingCrash?,
): StartupPromptState = when {
    !noticeAcknowledged -> StartupPromptState.Notice(errorReportsAvailable)
    // 看说明页时这个版本还没有错误报告，后来的版本有了：再看一次，好选开不开
    errorReportsAvailable && consent == TelemetryConsent.UNASKED -> StartupPromptState.Notice(errorReportsAvailable = true)
    errorReportsAvailable && crash != null && consent != TelemetryConsent.ENABLED -> StartupPromptState.SendCrash(crash)
    else -> StartupPromptState.None
}

@HiltViewModel
class StartupPromptViewModel @Inject constructor(
    private val notice: FirstRunNotice,
    private val telemetry: Telemetry,
) : ViewModel() {

    val state: StateFlow<StartupPromptState> = combine(
        notice.acknowledged,
        telemetry.consent,
        telemetry.pendingCrash,
    ) { acknowledged, consent, crash ->
        startupPromptState(acknowledged, telemetry.available, consent, crash)
    }.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        startupPromptState(
            notice.acknowledged.value,
            telemetry.available,
            telemetry.consent.value,
            telemetry.pendingCrash.value,
        ),
    )

    /** 看完说明页。有错误报告功能时按开关记下开不开；开启时，之前记下的崩溃也一起发。 */
    fun continueFromNotice(enableErrorReports: Boolean) {
        if (telemetry.available) telemetry.setConsent(enableErrorReports)
        notice.acknowledge()
    }

    fun sendCrash() {
        viewModelScope.launch { telemetry.sendPendingCrash() }
    }

    fun discardCrash() = telemetry.discardPendingCrash()

    fun alwaysSend() = telemetry.setConsent(true)
}
