package io.github.gladtbam.koi.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.AccountGate
import io.github.gladtbam.koi.core.data.LanguagePreference
import io.github.gladtbam.koi.core.data.PlaybackSettings
import io.github.gladtbam.koi.core.data.PlaybackSettingsRepository
import io.github.gladtbam.koi.core.data.PosterSizeSetting
import io.github.gladtbam.koi.core.data.SearchHistoryRepository
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.data.UiScaleSetting
import io.github.gladtbam.koi.core.data.subtitles.LocalSubtitleUsage
import io.github.gladtbam.koi.core.data.subtitles.LocalSubtitles
import io.github.gladtbam.koi.core.data.update.AppUpdates
import io.github.gladtbam.koi.core.data.update.AvailableUpdate
import io.github.gladtbam.koi.core.model.AudioPassthrough
import io.github.gladtbam.koi.core.model.DialogueBoost
import io.github.gladtbam.koi.core.model.HdrVideoMode
import io.github.gladtbam.koi.core.model.PosterSize
import io.github.gladtbam.koi.core.model.SecondarySubtitlePosition
import io.github.gladtbam.koi.core.model.SeekSeconds
import io.github.gladtbam.koi.core.model.ServerAuthenticator
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.SkipPreferences
import io.github.gladtbam.koi.core.model.StreamQuality
import io.github.gladtbam.koi.core.model.Telemetry
import io.github.gladtbam.koi.core.model.TelemetryConsent
import io.github.gladtbam.koi.core.model.TextSubtitleStyle
import io.github.gladtbam.koi.core.model.UiScale
import io.github.gladtbam.koi.feature.settings.update.UpdateSettingsState
import io.github.gladtbam.koi.feature.settings.update.installedVersionText
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** 设置页里的一个已保存账号。 */
data class AccountItem(
    val key: String,
    val userName: String,
    val serverName: String,
    val serverAddress: String,
    val serverType: ServerType,
    val serverVersion: String,
    val isActive: Boolean,
    /** 设了 PIN，换过去要输入。 */
    val locked: Boolean = false,
)

data class SettingsUiState(
    /** 按登录的先后，当前账号也在里面。 */
    val accounts: List<AccountItem> = emptyList(),
    val signingOut: Boolean = false,
    /** 有多个账号时，打开 Koi 先选谁在看。 */
    val askAccountOnStart: Boolean = true,
    /** 开始播放前按片源帧率切换屏幕刷新率。 */
    val autoFrameRate: Boolean = PlaybackSettings().autoFrameRate,
    /** 开始播放前按视频的大小切换输出的分辨率。 */
    val matchResolution: Boolean = PlaybackSettings().matchResolution,
    /** 剧集播完后马上播下一集。 */
    val autoPlayNext: Boolean = PlaybackSettings().autoPlayNext,
    val pauseInfo: Boolean = PlaybackSettings().pauseInfo,
    val skipPreferences: SkipPreferences = PlaybackSettings().skipPreferences,
    val seekSeconds: SeekSeconds = PlaybackSettings().seekSeconds,
    /** 续播时往回退几秒，0 表示不退。 */
    val resumeRewindSeconds: Int = PlaybackSettings().resumeRewindSeconds,
    /** 夜间模式，播放页的音轨面板里也能开关。 */
    val nightMode: Boolean = PlaybackSettings().nightMode,
    val audioPassthrough: AudioPassthrough = PlaybackSettings().audioPassthrough,
    val dolbyDigitalOutput: Boolean = PlaybackSettings().dolbyDigitalOutput,
    val dialogueBoost: DialogueBoost = PlaybackSettings().dialogueBoost,
    val languages: LanguagePreference = PlaybackSettings().languages,
    /** 开始播放时用的画质。 */
    val defaultQuality: StreamQuality = PlaybackSettings().defaultQuality,
    val lowerQualityOnSlowNetwork: Boolean = PlaybackSettings().lowerQualityOnSlowNetwork,
    /** 同时显示两条字幕时第二条放在哪。 */
    val secondarySubtitlePosition: SecondarySubtitlePosition = PlaybackSettings().secondarySubtitlePosition,
    /** SRT 等文字字幕的样式，在单独的页面里改。 */
    val textSubtitleStyle: TextSubtitleStyle = PlaybackSettings().textSubtitleStyle,
    /** 记下了几类本机软解跟不上的视频。 */
    val slowDecodingRecords: Int = 0,
    val hdrVideo: HdrVideoMode = PlaybackSettings().hdrVideo,
    /** 当前账号能不能让服务器转码视频；还没从服务器读到时当作能。 */
    val canTranscodeVideo: Boolean = true,
    /** 这个安装包能不能发错误报告；无遥测版为 false，不显示开关。 */
    val errorReportsAvailable: Boolean = false,
    val errorReportsEnabled: Boolean = false,
) {
    val activeAccount: AccountItem? get() = accounts.firstOrNull { it.isActive }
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
    private val authenticator: ServerAuthenticator,
    private val playbackSettings: PlaybackSettingsRepository,
    private val searchHistory: SearchHistoryRepository,
    private val telemetry: Telemetry,
    private val updates: AppUpdates,
    private val posterSizeSetting: PosterSizeSetting,
    private val uiScaleSetting: UiScaleSetting,
    private val localSubtitles: LocalSubtitles,
) : ViewModel() {

    val posterSize: StateFlow<PosterSize> = posterSizeSetting.size

    fun setPosterSize(size: PosterSize) = posterSizeSetting.set(size)

    val uiScale: StateFlow<UiScale> = uiScaleSetting.scale

    fun setUiScale(scale: UiScale) = uiScaleSetting.set(scale)

    private val _localSubtitleUsage = MutableStateFlow<LocalSubtitleUsage?>(null)

    /** 从手机传来的字幕一共多少；还没读时为 null。 */
    val localSubtitleUsage: StateFlow<LocalSubtitleUsage?> = _localSubtitleUsage.asStateFlow()

    init {
        refreshLocalSubtitles()
    }

    private fun refreshLocalSubtitles() {
        viewModelScope.launch { _localSubtitleUsage.value = localSubtitles.usage() }
    }

    fun clearLocalSubtitles() {
        viewModelScope.launch {
            localSubtitles.clear()
            _localSubtitleUsage.value = localSubtitles.usage()
        }
    }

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
                    userName = session.userName,
                    serverName = session.server.name,
                    serverAddress = session.server.baseUrl,
                    serverType = session.server.type,
                    serverVersion = session.server.version,
                    isActive = session.key == active?.key,
                    locked = session.key in lock.locked,
                )
            },
            signingOut = signingOut,
            askAccountOnStart = lock.askOnStart,
            autoFrameRate = settings.autoFrameRate,
            matchResolution = settings.matchResolution,
            autoPlayNext = settings.autoPlayNext,
            pauseInfo = settings.pauseInfo,
            skipPreferences = settings.skipPreferences,
            seekSeconds = settings.seekSeconds,
            resumeRewindSeconds = settings.resumeRewindSeconds,
            nightMode = settings.nightMode,
            audioPassthrough = settings.audioPassthrough,
            dolbyDigitalOutput = settings.dolbyDigitalOutput,
            dialogueBoost = settings.dialogueBoost,
            languages = settings.languages,
            defaultQuality = settings.defaultQuality,
            lowerQualityOnSlowNetwork = settings.lowerQualityOnSlowNetwork,
            secondarySubtitlePosition = settings.secondarySubtitlePosition,
            textSubtitleStyle = settings.textSubtitleStyle,
            slowDecodingRecords = settings.slowSoftwareDecoding.size,
            hdrVideo = settings.hdrVideo,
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

    fun setAutoFrameRate(enabled: Boolean) {
        viewModelScope.launch { playbackSettings.setAutoFrameRate(enabled) }
    }

    fun setMatchResolution(enabled: Boolean) {
        viewModelScope.launch { playbackSettings.update { it.copy(matchResolution = enabled) } }
    }

    fun setAutoPlayNext(enabled: Boolean) {
        viewModelScope.launch { playbackSettings.setAutoPlayNext(enabled) }
    }

    fun setPauseInfo(enabled: Boolean) {
        viewModelScope.launch { playbackSettings.update { it.copy(pauseInfo = enabled) } }
    }

    fun setLanguages(languages: LanguagePreference) {
        viewModelScope.launch { playbackSettings.setLanguages(languages) }
    }

    fun updateSkipPreferences(transform: (SkipPreferences) -> SkipPreferences) {
        viewModelScope.launch { playbackSettings.update { it.copy(skipPreferences = transform(it.skipPreferences)) } }
    }

    fun updateSeekSeconds(transform: (SeekSeconds) -> SeekSeconds) {
        viewModelScope.launch { playbackSettings.update { it.copy(seekSeconds = transform(it.seekSeconds)) } }
    }

    fun setResumeRewind(seconds: Int) {
        viewModelScope.launch { playbackSettings.update { it.copy(resumeRewindSeconds = seconds) } }
    }

    fun setDialogueBoost(level: DialogueBoost) {
        viewModelScope.launch { playbackSettings.setDialogueBoost(level) }
    }

    fun updateAudioPassthrough(transform: (AudioPassthrough) -> AudioPassthrough) {
        viewModelScope.launch { playbackSettings.update { it.copy(audioPassthrough = transform(it.audioPassthrough)) } }
    }

    fun setDolbyDigitalOutput(enabled: Boolean) {
        viewModelScope.launch { playbackSettings.setDolbyDigitalOutput(enabled) }
    }

    fun setNightMode(enabled: Boolean) {
        viewModelScope.launch { playbackSettings.setNightMode(enabled) }
    }

    fun setLowerQualityOnSlowNetwork(enabled: Boolean) {
        viewModelScope.launch { playbackSettings.setLowerQualityOnSlowNetwork(enabled) }
    }

    fun setDefaultQuality(quality: StreamQuality) {
        viewModelScope.launch { playbackSettings.setDefaultQuality(quality) }
    }

    fun setSecondarySubtitlePosition(position: SecondarySubtitlePosition) {
        viewModelScope.launch { playbackSettings.setSecondarySubtitlePosition(position) }
    }

    fun setHdrVideo(mode: HdrVideoMode) {
        viewModelScope.launch { playbackSettings.setHdrVideo(mode) }
    }

    fun setErrorReports(enabled: Boolean) {
        telemetry.setConsent(enabled)
    }

    fun clearDecodeRecords() {
        viewModelScope.launch { playbackSettings.clearSlowSoftwareDecoding() }
    }

    fun switchTo(key: String) {
        if (signingOut.value) return
        viewModelScope.launch { gate.enter(key) }
    }

    /** 换到有 PIN 的账号；[pin] 不对时返回 false。 */
    suspend fun unlock(key: String, pin: String): Boolean = !signingOut.value && gate.enter(key, pin)

    /** 给当前账号设 PIN。 */
    fun setPin(pin: String) {
        viewModelScope.launch { sessionRepository.activeSession.first()?.let { gate.setPin(it.key, pin) } }
    }

    /** 去掉当前账号的 PIN；[pin] 不对时返回 false。 */
    suspend fun clearPin(pin: String): Boolean =
        sessionRepository.activeSession.first()?.let { gate.clearPin(it.key, pin) } ?: true

    fun setAskAccountOnStart(enabled: Boolean) {
        viewModelScope.launch { gate.setAskOnStart(enabled) }
    }

    /**
     * 退出当前账号：先让服务器作废令牌，再删掉本地会话。
     * 还有别的账号时改用最近登录的那个（有 PIN 时先回到选账号），没有就回到登录流程。
     */
    fun signOut() {
        if (signingOut.value) return
        signingOut.value = true
        viewModelScope.launch {
            val current = sessionRepository.activeSession.first() ?: return@launch
            // 服务器连不上也照样退出，logout 自己有超时
            authenticator.logout(current)
            val next = sessionRepository.sessions.first().lastOrNull { it.key != current.key }
            // 不留下搜过什么；进度和收藏在服务器上，其他按账号记的设置重新登录后还能用
            searchHistory.clear(current.key)
            gate.leave(current.key, next = next?.key)
        }
    }
}
