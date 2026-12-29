package io.github.gladtbam.koi.feature.settings.startup

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.FirstRunNotice
import io.github.gladtbam.koi.core.data.SettingsLock
import io.github.gladtbam.koi.core.data.update.AppUpdates
import io.github.gladtbam.koi.core.data.update.AvailableUpdate
import io.github.gladtbam.koi.core.data.update.UpdateDownload
import io.github.gladtbam.koi.core.model.PendingCrash
import io.github.gladtbam.koi.core.model.Telemetry
import io.github.gladtbam.koi.core.model.TelemetryConsent
import io.github.gladtbam.koi.feature.settings.update.installedVersionText
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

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

    /** 自动检查找到了新版本。 */
    data class Update(val update: AvailableUpdate) : StartupPromptState
}

internal fun startupPromptState(
    noticeAcknowledged: Boolean,
    errorReportsAvailable: Boolean,
    consent: TelemetryConsent,
    crash: PendingCrash?,
    update: AvailableUpdate? = null,
): StartupPromptState = when {
    !noticeAcknowledged -> StartupPromptState.Notice(errorReportsAvailable)
    // 看说明页时这个版本还没有错误报告，后来的版本有了：再看一次，好选开不开
    errorReportsAvailable &&
        consent == TelemetryConsent.UNASKED -> StartupPromptState.Notice(errorReportsAvailable = true)
    errorReportsAvailable && crash != null && consent != TelemetryConsent.ENABLED -> StartupPromptState.SendCrash(crash)
    update != null -> StartupPromptState.Update(update)
    else -> StartupPromptState.None
}

@HiltViewModel
class StartupPromptViewModel @Inject constructor(
    private val notice: FirstRunNotice,
    private val telemetry: Telemetry,
    private val updates: AppUpdates,
    settingsLock: SettingsLock,
) : ViewModel() {

    /** 设置上了锁时不能在提示里打开错误报告，那是设置里的一项。 */
    val canAlwaysSend: StateFlow<Boolean> =
        settingsLock.enabled.map { !it }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val state: StateFlow<StartupPromptState> = combine(
        notice.acknowledged,
        telemetry.consent,
        telemetry.pendingCrash,
        updates.prompt,
    ) { acknowledged, consent, crash, update ->
        startupPromptState(acknowledged, telemetry.available, consent, crash, update)
    }.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        startupPromptState(
            notice.acknowledged.value,
            telemetry.available,
            telemetry.consent.value,
            telemetry.pendingCrash.value,
            updates.prompt.value,
        ),
    )

    val updateDownload: StateFlow<UpdateDownload> = updates.download

    val installedVersion: String = installedVersionText(updates.currentVersion, updates.currentCommit)

    init {
        // 说明页里写了会连 GitHub 检查更新：看过说明页才检查
        viewModelScope.launch {
            notice.acknowledged.first { it }
            updates.checkIfDue()
        }
    }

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

    fun startUpdate(update: AvailableUpdate) = updates.startDownload(update)

    fun cancelUpdate() = updates.cancelDownload()

    fun reinstallUpdate() = updates.reinstall()

    /** 以后再说：关掉提示；下载失败或交给系统安装后关掉时，回到没开始下载的样子。 */
    fun updateLater() {
        updates.cancelDownload()
        updates.dismissPrompt()
    }

    fun skipUpdate(update: AvailableUpdate) {
        updates.cancelDownload()
        updates.skip(update)
    }
}
