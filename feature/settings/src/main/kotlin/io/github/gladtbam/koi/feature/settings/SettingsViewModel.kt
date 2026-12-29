package io.github.gladtbam.koi.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.AccountGate
import io.github.gladtbam.koi.core.data.KeyBindings
import io.github.gladtbam.koi.core.data.ParallelLoadingSetting
import io.github.gladtbam.koi.core.data.PlaybackSettings
import io.github.gladtbam.koi.core.data.PlaybackSettingsRepository
import io.github.gladtbam.koi.core.data.PosterSizeSetting
import io.github.gladtbam.koi.core.data.RemoteKeyBindings
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.data.SignOut
import io.github.gladtbam.koi.core.data.TitleDisplaySetting
import io.github.gladtbam.koi.core.data.UiScaleSetting
import io.github.gladtbam.koi.core.data.network.LocalNetworkAccess
import io.github.gladtbam.koi.core.data.network.LocalNetworkState
import io.github.gladtbam.koi.core.data.update.AppUpdates
import io.github.gladtbam.koi.core.data.update.AvailableUpdate
import io.github.gladtbam.koi.core.model.ItemImage
import io.github.gladtbam.koi.core.model.PinCheck
import io.github.gladtbam.koi.core.model.PosterSize
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Telemetry
import io.github.gladtbam.koi.core.model.TelemetryConsent
import io.github.gladtbam.koi.core.model.TitleDisplay
import io.github.gladtbam.koi.core.model.UiScale
import io.github.gladtbam.koi.feature.settings.update.UpdateSettingsState
import io.github.gladtbam.koi.feature.settings.update.installedVersionText
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** 设置页里的一个已保存账号。 */
data class AccountItem(
    val key: String,
    /** 用户起的名字，没起过时和 [userName] 一样。 */
    val name: String,
    /** 服务器上的用户名。 */
    val userName: String,
    val serverName: String,
    val serverAddress: String,
    val serverType: ServerType,
    val serverVersion: String,
    /** 填过服务器的 MAC 地址，打开 Koi 时会唤醒它。 */
    val wakesServer: Boolean,
    /** 允许用几个连接同时读这台服务器的视频。 */
    val parallelLoading: Boolean,
    val avatar: ItemImage?,
    val isActive: Boolean,
    /** 设了 PIN，换过去要输入。 */
    val locked: Boolean = false,
    /** 是服务器的管理员，可以扫描媒体库。 */
    val administrator: Boolean = false,
)

data class SettingsUiState(
    /** 按用户排的顺序，当前账号也在里面。 */
    val accounts: List<AccountItem> = emptyList(),
    val signingOut: Boolean = false,
    /** 有多个账号时，打开 Koi 先选谁在看。 */
    val askAccountOnStart: Boolean = true,
    val playback: PlaybackSettings = PlaybackSettings(),
    /** 当前账号能不能让服务器转码视频；还没从服务器读到时当作能。 */
    val canTranscodeVideo: Boolean = true,
    /** 这个安装包能不能发错误报告；无遥测版为 false，不显示开关。 */
    val errorReportsAvailable: Boolean = false,
    val errorReportsEnabled: Boolean = false,
) {
    val activeAccount: AccountItem? get() = accounts.firstOrNull { it.isActive }

    /** 播放时遥控器各个键的操作，按键说明里列出来。 */
    val keyBindings: KeyBindings
        get() = RemoteKeyBindings.resolveAll(playback.remoteKeyBindings, playback.remoteLongPressBindings)
}

/**
 * 设置页：已保存的账号（切换、退出当前账号）和播放设置。
 *
 * 切换和退出都只改会话，应用会随之回到新账号的首页（或登录流程），这个页面也就关了。
 */
@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val sessionRepository: SessionRepository,
    private val gate: AccountGate,
    private val playbackSettings: PlaybackSettingsRepository,
    private val signOutAccount: SignOut,
    private val telemetry: Telemetry,
    private val updates: AppUpdates,
    private val posterSizeSetting: PosterSizeSetting,
    private val uiScaleSetting: UiScaleSetting,
    private val titleDisplaySetting: TitleDisplaySetting,
    private val localNetwork: LocalNetworkAccess,
    private val parallelLoading: ParallelLoadingSetting,
) : ViewModel() {

    /** 改当前账号的服务器的，它上面的几个账号一起变。 */
    fun setParallelLoading(enabled: Boolean) {
        viewModelScope.launch {
            sessionRepository.activeSession.first()?.let { parallelLoading.set(it.server, enabled) }
        }
    }

    val posterSize: StateFlow<PosterSize> = posterSizeSetting.size

    fun setPosterSize(size: PosterSize) = posterSizeSetting.set(size)

    val titleDisplay: StateFlow<TitleDisplay> = titleDisplaySetting.display

    fun setTitleDisplay(display: TitleDisplay) = titleDisplaySetting.set(display)

    val uiScale: StateFlow<UiScale> = uiScaleSetting.scale

    fun setUiScale(scale: UiScale) = uiScaleSetting.set(scale)

    private val signingOut = MutableStateFlow(false)

    val uiState: StateFlow<SettingsUiState> = combine(
        sessionRepository.sessions,
        sessionRepository.activeSession,
        signingOut,
        playbackSettings.settings,
        combine(telemetry.consent, gate.settings, ::Pair),
    ) { sessions, active, signingOut, settings, (consent, lock) ->
        SettingsUiState(
            accounts = sessions.map { session ->
                AccountItem(
                    key = session.key,
                    name = session.displayName,
                    userName = session.userName,
                    serverName = session.server.name,
                    serverAddress = session.server.baseUrl,
                    wakesServer = session.server.macAddress != null,
                    parallelLoading = session.server.parallelLoading,
                    serverType = session.server.type,
                    serverVersion = session.server.version,
                    avatar = session.avatar,
                    isActive = session.key == active?.key,
                    locked = session.key in lock.locked,
                    administrator = session.administrator,
                )
            },
            signingOut = signingOut,
            askAccountOnStart = lock.askOnStart,
            playback = settings,
            canTranscodeVideo = active?.permissions?.videoTranscoding != false,
            errorReportsAvailable = telemetry.available,
            errorReportsEnabled = consent == TelemetryConsent.ENABLED,
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, SettingsUiState())

    private val installedVersion = installedVersionText(updates.currentVersion, updates.currentCommit)

    /** “关于”里检查更新的几行。 */
    val updateState: StateFlow<UpdateSettingsState> = combine(
        updates.status,
        updates.download,
        updates.autoCheck,
        updates.testChannel,
    ) { status, download, autoCheck, testChannel ->
        UpdateSettingsState(status, download, autoCheck, testChannel, installedVersion)
    }.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        UpdateSettingsState(
            updates.status.value,
            updates.download.value,
            updates.autoCheck.value,
            updates.testChannel.value,
            installedVersion,
        ),
    )

    fun checkForUpdates() = updates.check()

    fun setAutoCheckUpdates(enabled: Boolean) = updates.setAutoCheck(enabled)

    fun setTestUpdates(enabled: Boolean) = updates.setTestChannel(enabled)

    fun startUpdate(update: AvailableUpdate) = updates.startDownload(update)

    fun cancelUpdate() = updates.cancelDownload()

    fun reinstallUpdate() = updates.reinstall()

    fun skipUpdate(update: AvailableUpdate) = updates.skip(update)

    /** 改播放设置里的一项或几项。 */
    fun updatePlayback(transform: (PlaybackSettings) -> PlaybackSettings) {
        viewModelScope.launch { playbackSettings.update(transform) }
    }

    /** 用户没有允许 Koi 连接局域网。 */
    val localNetworkBlocked: StateFlow<Boolean> = localNetwork.state
        .map { it != LocalNetworkState.ALLOWED }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    fun allowLocalNetwork() {
        viewModelScope.launch { localNetwork.request() }
    }

    /** 接收投屏要用局域网，没有允许时打开开关就问。 */
    fun setCastReceiver(enabled: Boolean) {
        updatePlayback { it.copy(castReceiver = enabled) }
        if (enabled) allowLocalNetwork()
    }

    fun setErrorReports(enabled: Boolean) {
        telemetry.setConsent(enabled)
    }

    fun switchTo(key: String) {
        if (signingOut.value) return
        viewModelScope.launch { gate.enter(key) }
    }

    /** 换到有 PIN 的账号；正在退出账号时不换。 */
    suspend fun unlock(key: String, pin: String): PinCheck =
        if (signingOut.value) PinCheck.Wrong else gate.enter(key, pin)

    /** 给当前账号设 PIN。 */
    fun setPin(pin: String) {
        viewModelScope.launch { sessionRepository.activeSession.first()?.let { gate.setPin(it.key, pin) } }
    }

    /** 去掉当前账号的 PIN；[pin] 不对时留着。 */
    suspend fun clearPin(pin: String): PinCheck =
        sessionRepository.activeSession.first()?.let { gate.clearPin(it.key, pin) } ?: PinCheck.Right

    fun setAskAccountOnStart(enabled: Boolean) {
        viewModelScope.launch { gate.setAskOnStart(enabled) }
    }

    /** 退出当前账号。 */
    fun signOut() {
        if (signingOut.value) return
        signingOut.value = true
        viewModelScope.launch {
            signOutAccount(sessionRepository.activeSession.first() ?: return@launch)
        }
    }
}
