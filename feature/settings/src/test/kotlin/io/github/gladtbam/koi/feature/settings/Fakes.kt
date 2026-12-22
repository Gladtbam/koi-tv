package io.github.gladtbam.koi.feature.settings

import io.github.gladtbam.koi.core.data.AccountGate
import io.github.gladtbam.koi.core.data.AccountGateState
import io.github.gladtbam.koi.core.data.AccountLockSettings
import io.github.gladtbam.koi.core.data.LanguagePreference
import io.github.gladtbam.koi.core.data.PlaybackSettings
import io.github.gladtbam.koi.core.data.PlaybackSettingsRepository
import io.github.gladtbam.koi.core.data.PosterSizeSetting
import io.github.gladtbam.koi.core.data.RemoteAction
import io.github.gladtbam.koi.core.data.RemoteKeyBindings
import io.github.gladtbam.koi.core.data.SearchHistoryRepository
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.data.UiScaleSetting
import io.github.gladtbam.koi.core.data.certificates.certificateAt
import io.github.gladtbam.koi.core.data.update.AppUpdates
import io.github.gladtbam.koi.core.data.update.AvailableUpdate
import io.github.gladtbam.koi.core.data.update.UpdateDownload
import io.github.gladtbam.koi.core.data.update.UpdateStatus
import io.github.gladtbam.koi.core.model.AddressCheck
import io.github.gladtbam.koi.core.model.DialogueBoost
import io.github.gladtbam.koi.core.model.DiscoveredServer
import io.github.gladtbam.koi.core.model.HdrVideoMode
import io.github.gladtbam.koi.core.model.PlaybackPermissions
import io.github.gladtbam.koi.core.model.PosterSize
import io.github.gladtbam.koi.core.model.QuickConnectState
import io.github.gladtbam.koi.core.model.SecondarySubtitlePosition
import io.github.gladtbam.koi.core.model.ServerAuthenticator
import io.github.gladtbam.koi.core.model.ServerCertificate
import io.github.gladtbam.koi.core.model.ServerCertificates
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.StreamQuality
import io.github.gladtbam.koi.core.model.SubtitleLook
import io.github.gladtbam.koi.core.model.TextSubtitleStyle
import io.github.gladtbam.koi.core.model.UiScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.rules.TestWatcher
import org.junit.runner.Description

private val server = ServerInfo(
    id = "server-1",
    name = "家里的 NAS",
    version = "12.0.0",
    type = ServerType.JELLYFIN,
    baseUrl = "http://192.168.1.10:8096",
)

val xiaoming = Session(server, userId = "user-1", userName = "小明", accessToken = "token-1")
val xiaohong = Session(server, userId = "user-2", userName = "小红", accessToken = "token-2")
val xiaogang = Session(server, userId = "user-3", userName = "小刚", accessToken = "token-3")

/** 和真的仓库一样能保存多个账号，规则照 DataStoreSessionRepository。 */
class FakeSessionRepository(saved: List<Session>, active: Session?) : SessionRepository {
    private val state = MutableStateFlow(saved to active?.key)

    override val sessions: Flow<List<Session>> = state.map { it.first }

    override val activeSession: Flow<Session?> = state.map { (list, key) -> list.firstOrNull { it.key == key } }

    val activeKey: String? get() = state.value.second
    val savedKeys: List<String> get() = state.value.first.map { it.key }

    override suspend fun setActive(session: Session) {
        val (list, _) = state.value
        state.value = (list.filterNot { it.key == session.key } + session) to session.key
    }

    override suspend fun switchTo(key: String) {
        val (list, active) = state.value
        state.value = list to (if (list.any { it.key == key }) key else active)
    }

    override suspend fun expire(key: String) {
        val (list, active) = state.value
        state.value = list.filterNot { it.key == active } to null
    }

    override suspend fun setPermissions(key: String, permissions: PlaybackPermissions) = error("测试里用不到")

    override suspend fun remove(key: String, next: String?) {
        val (list, active) = state.value
        val remaining = list.filterNot { it.key == key }
        val newActive = when {
            active != key -> active
            remaining.any { it.key == next } -> next
            else -> null
        }
        state.value = remaining to newActive
    }
}

class FakePlaybackSettingsRepository(initial: PlaybackSettings = PlaybackSettings()) : PlaybackSettingsRepository {
    private val state = MutableStateFlow(initial)

    override val settings: Flow<PlaybackSettings> = state

    val current: PlaybackSettings get() = state.value

    override suspend fun update(transform: (PlaybackSettings) -> PlaybackSettings) {
        state.value = transform(state.value)
    }

    override suspend fun setAutoFrameRate(enabled: Boolean) {
        state.value = state.value.copy(autoFrameRate = enabled)
    }

    override suspend fun setDefaultQuality(quality: StreamQuality) {
        state.value = state.value.copy(defaultQuality = quality)
    }

    override suspend fun setLowerQualityOnSlowNetwork(enabled: Boolean) {
        state.value = state.value.copy(lowerQualityOnSlowNetwork = enabled)
    }

    override suspend fun setSecondarySubtitlePosition(position: SecondarySubtitlePosition) {
        state.value = state.value.copy(secondarySubtitlePosition = position)
    }

    override suspend fun updateTextSubtitleStyle(transform: (TextSubtitleStyle) -> TextSubtitleStyle) {
        state.value = state.value.copy(textSubtitleStyle = transform(state.value.textSubtitleStyle))
    }

    override suspend fun updateSubtitleLook(transform: (SubtitleLook) -> SubtitleLook) {
        state.value = state.value.copy(subtitleLook = transform(state.value.subtitleLook))
    }

    override suspend fun setHdrVideo(mode: HdrVideoMode) {
        state.value = state.value.copy(hdrVideo = mode)
    }

    override suspend fun setRemoteKeyAction(keys: Collection<Int>, action: RemoteAction) {
        state.value = state.value.copy(remoteKeyBindings = RemoteKeyBindings.withAction(state.value.remoteKeyBindings, keys, action))
    }

    override suspend fun setRemoteLongPressAction(keys: Collection<Int>, action: RemoteAction) {
        state.value = state.value.copy(
            remoteLongPressBindings = RemoteKeyBindings.withLongPressAction(state.value.remoteLongPressBindings, keys, action),
        )
    }

    override suspend fun setAutoPlayNext(enabled: Boolean) {
        state.value = state.value.copy(autoPlayNext = enabled)
    }

    override suspend fun setLanguages(languages: LanguagePreference) {
        state.value = state.value.copy(languages = languages)
    }

    override suspend fun setDialogueBoost(level: DialogueBoost) {
        state.value = state.value.copy(dialogueBoost = level)
    }

    override suspend fun setDolbyDigitalOutput(enabled: Boolean) {
        state.value = state.value.copy(dolbyDigitalOutput = enabled)
    }

    override suspend fun setNightMode(enabled: Boolean) {
        state.value = state.value.copy(nightMode = enabled)
    }

    override suspend fun setAudioDelay(millis: Long) {
        state.value = state.value.copy(audioDelayMillis = millis)
    }

    override suspend fun resetRemoteKeys() {
        state.value = state.value.copy(remoteKeyBindings = emptyMap(), remoteLongPressBindings = emptyMap())
    }

    override suspend fun recordSlowSoftwareDecoding(key: String) {
        state.value = state.value.copy(slowSoftwareDecoding = state.value.slowSoftwareDecoding + key)
    }

    override suspend fun clearSlowSoftwareDecoding() {
        state.value = state.value.copy(slowSoftwareDecoding = emptySet())
    }
}

class FakeServerAuthenticator : ServerAuthenticator {
    val loggedOut = mutableListOf<String>()

    override fun discoverLocalServers(): Flow<DiscoveredServer> = emptyFlow()
    override suspend fun connect(address: String): ServerResult<ServerInfo> = error("测试里用不到")
    override suspend fun checkAddress(server: ServerInfo, address: String): AddressCheck = error("测试里用不到")

    override suspend fun authenticateByName(server: ServerInfo, username: String, password: String) =
        error("测试里用不到")
    override suspend fun isQuickConnectEnabled(server: ServerInfo) = false
    override fun quickConnect(server: ServerInfo): Flow<QuickConnectState> = emptyFlow()
    override suspend fun logout(session: Session) {
        loggedOut += session.key
    }
}

/** 记下调用，状态由测试直接改。 */
class FakeAppUpdates(
    override val available: Boolean = true,
    override val currentVersion: String = "0.8.0",
    override val currentCommit: String? = null,
) : AppUpdates {
    override val autoCheck = MutableStateFlow(true)
    override val testChannel = MutableStateFlow(false)
    override val status = MutableStateFlow<UpdateStatus>(UpdateStatus.Idle(null))
    override val download = MutableStateFlow<UpdateDownload>(UpdateDownload.None)
    override val prompt = MutableStateFlow<AvailableUpdate?>(null)
    val calls = mutableListOf<String>()

    override fun checkIfDue() {
        calls += "checkIfDue"
    }

    override fun check() {
        calls += "check"
    }

    override fun setAutoCheck(enabled: Boolean) {
        autoCheck.value = enabled
    }

    override fun setTestChannel(enabled: Boolean) {
        testChannel.value = enabled
    }

    override fun dismissPrompt() {
        prompt.value = null
    }

    override fun skip(update: AvailableUpdate) {
        calls += "skip ${update.versionName}"
        prompt.value = null
    }

    override fun startDownload(update: AvailableUpdate) {
        calls += "download ${update.versionName}"
    }

    override fun reinstall() {
        calls += "reinstall"
    }

    override fun cancelDownload() {
        calls += "cancel"
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule(
    private val dispatcher: TestDispatcher = UnconfinedTestDispatcher(),
) : TestWatcher() {
    override fun starting(description: Description) = Dispatchers.setMain(dispatcher)
    override fun finished(description: Description) = Dispatchers.resetMain()
}

/** 换账号直接改 [sessions]；[pins] 里有的账号要用对应的 PIN。 */
class FakeAccountGate(private val sessions: SessionRepository, val pins: MutableMap<String, String> = mutableMapOf()) : AccountGate {
    private val lock = MutableStateFlow(AccountLockSettings(locked = pins.keys.toSet()))
    override val settings: Flow<AccountLockSettings> = lock
    override val state: Flow<AccountGateState> get() = error("测试里用不到")

    override suspend fun signIn(session: Session) = sessions.setActive(session)

    override suspend fun enter(key: String, pin: String?): Boolean {
        if (pins[key] != null && pins[key] != pin) return false
        sessions.switchTo(key)
        return true
    }

    override suspend fun leave(key: String, next: String?) = sessions.remove(key, next)

    override suspend fun isOpen(key: String) = key !in pins

    override suspend fun setPin(key: String, pin: String) {
        pins[key] = pin
        lock.value = lock.value.copy(locked = pins.keys.toSet())
    }

    override suspend fun clearPin(key: String, pin: String): Boolean {
        if (pins[key] != pin) return false
        pins -= key
        lock.value = lock.value.copy(locked = pins.keys.toSet())
        return true
    }

    override suspend fun setAskOnStart(enabled: Boolean) {
        lock.value = lock.value.copy(askOnStart = enabled)
    }

    override fun setForeground(visible: Boolean) = Unit
}

/** 按账号记下搜过的词，最近的在前。 */
class FakeSearchHistoryRepository : SearchHistoryRepository {
    val accounts = MutableStateFlow(emptyMap<String, List<String>>())

    override fun history(accountKey: String): Flow<List<String>> = accounts.map { it[accountKey].orEmpty() }

    override suspend fun record(accountKey: String, query: String) {
        accounts.value += accountKey to (listOf(query) + (accounts.value[accountKey].orEmpty() - query))
    }

    override suspend fun clear(accountKey: String) {
        accounts.value -= accountKey
    }
}

/** 测试用的证书记录：[reject] 相当于连的时候没通过验证，[trusted] 是信任过的。 */
internal class FakeCertificates : ServerCertificates {
    override val rejected = MutableStateFlow(emptyMap<String, ServerCertificate>())
    val trusted = mutableListOf<ServerCertificate>()

    override fun rejectedAt(address: String) = certificateAt(address, rejected.value)

    override fun forgetRejected(address: String) {
        rejectedAt(address)?.let { stale -> rejected.update { it - stale.endpoint } }
    }

    override fun trust(certificate: ServerCertificate) {
        trusted += certificate
        rejected.update { it - certificate.endpoint }
    }

    fun reject(certificate: ServerCertificate) = rejected.update { it + (certificate.endpoint to certificate) }
}

internal fun testCertificate(endpoint: String, sha256: String = "aa") =
    ServerCertificate(endpoint, sha256, subject = "NAS", validFromMillis = 0, validUntilMillis = 1, replacesTrusted = false)

internal class FakeUiScale : UiScaleSetting {
    override val scale = MutableStateFlow(UiScale.STANDARD)

    override fun set(scale: UiScale) {
        this.scale.value = scale
    }
}

internal class FakePosterSize : PosterSizeSetting {
    override val size = MutableStateFlow(PosterSize.MEDIUM)

    override fun set(size: PosterSize) {
        this.size.value = size
    }
}
