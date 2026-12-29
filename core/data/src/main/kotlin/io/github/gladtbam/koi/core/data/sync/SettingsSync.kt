package io.github.gladtbam.koi.core.data.sync

import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.core.Serializer
import io.github.gladtbam.koi.core.data.ReadySession
import io.github.gladtbam.koi.core.data.StoredJsonSerializer
import io.github.gladtbam.koi.core.model.ClientSettings
import io.github.gladtbam.koi.core.model.ClientSettingsService
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import java.util.UUID
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

enum class SyncStatus {
    OFF,
    ON,

    /** 开着，但是上一次没成，比如连不上服务器。 */
    FAILING,
}

/** 开同步时服务器上已经有设置：留哪一份。 */
enum class SettingsSide { SERVER, THIS_TV }

sealed interface TurnOnResult {
    data object Done : TurnOnResult

    /** 服务器上有一份不一样的，要选 [SettingsSide]。什么都还没改。 */
    data object Choose : TurnOnResult

    data class Failed(val error: ServerError) : TurnOnResult
}

/**
 * 把设置存在服务器的账号下，几台电视登录同一个账号时共用。每个账号在每台电视上各自开关，默认关着。
 * 哪些设置会同步见 [SyncedSettingsCodec]，两台电视都改过时怎么合见 [SyncRules]。
 *
 * 除了首页布局，这些设置是整台电视共用的。开了同步的账号各有自己的一套，进入那个账号时换上；
 * 没开的账号共用电视自己的那一套。所以换账号不会把一个账号的设置带到另一个账号的服务器上，
 * 关掉同步时留着正在用的，成为电视自己的。
 */
interface SettingsSync {

    /** 应用启动时调用。 */
    fun start(scope: CoroutineScope)

    fun status(accountKey: String): Flow<SyncStatus>

    /** 给 [session] 开同步。[keep] 为 null 时，服务器上有不一样的就返回 [TurnOnResult.Choose]。 */
    suspend fun turnOn(session: Session, keep: SettingsSide? = null): TurnOnResult

    /** 关掉，电视上和服务器上的设置都留着。 */
    suspend fun turnOff(accountKey: String)

    /**
     * 删掉服务器上的，然后关掉。没删成时返回原因，同步照旧开着。
     * 别的电视读到服务器上没有了，也跟着关掉，不会再写回去。
     */
    suspend fun clearServer(session: Session): ServerError?

    /** 进入账号 [accountKey] 时，在显示它的页面之前调用：换上它的那一套设置。 */
    suspend fun activate(accountKey: String)

    /** 退出账号 [accountKey] 时忘掉它同步到了哪里，服务器上的留着。[isLast] 表示电视上没有别的账号了。 */
    suspend fun forget(accountKey: String, isLast: Boolean)
}

/** 一个开了同步的账号。[shared] 是离开它时换下来的那一套，回来时再换上。 */
@Serializable
internal data class SyncedAccount(val progress: SyncProgress, val shared: JsonObject? = null)

@Serializable
internal data class StoredSync(
    /** 开了同步的账号，键是 [Session.key]。 */
    val accounts: Map<String, SyncedAccount> = emptyMap(),
    /** 电视上现在是哪个账号的那一套；null 是电视自己的。账号已经退出时也可能还是它，进入下一个账号时换掉。 */
    val loaded: String? = null,
    /** 电视自己的那一套，换上某个账号的时候存在这里。 */
    val own: JsonObject? = null,
    /** 正在换成 [loaded] 的那一套。换到一半时 Koi 被关掉的话，下次接着换，这时电视上的不能当作任何一套存起来。 */
    val switching: Boolean = false,
) {
    fun isLoaded(accountKey: String): Boolean = loaded == accountKey && accountKey in accounts && !switching

    fun withProgress(accountKey: String, progress: SyncProgress): StoredSync {
        val account = accounts[accountKey] ?: return this
        return copy(accounts = accounts + (accountKey to account.copy(progress = progress)))
    }

    /** 把换下来的 [shared] 存到 [loaded] 那里；那个账号已经退出了就不要了。 */
    fun parked(shared: JsonObject): StoredSync {
        val key = loaded ?: return copy(own = shared)
        val account = accounts[key] ?: return this
        return copy(accounts = accounts + (key to account.copy(shared = shared)))
    }

    /** 关掉 [accountKey] 的同步。正在用它的那一套时，那一套成为电视自己的。 */
    fun without(accountKey: String): StoredSync =
        if (loaded == accountKey) StoredSync(accounts - accountKey) else copy(accounts = accounts - accountKey)
}

internal object StoredSyncSerializer : Serializer<StoredSync> by StoredJsonSerializer(
    StoredSync.serializer(),
    StoredSync(),
    "同步进度",
)

/**
 * 什么时候同步：打开 Koi、切回来、换到这个账号时读一次服务器，改了设置后过一小会儿写上去，写完再读一次确认。
 * 没成的过一会儿再试；没写上去的改动就在 [StoredSync] 和设置本身的差别里，关掉 Koi 也不会丢。
 *
 * 播放时不换电视上的设置，免得正在播的突然变样，等播放页关了再换；播放时在面板里改的照样写上去。
 *
 * 登录失效时只是不再试，不让账号退出：首页自己会发现。日志里只写失败的原因，不写内容。
 */
internal class DefaultSettingsSync(
    private val store: DataStore<StoredSync>,
    private val settings: SyncedSettingsStore,
    private val service: ClientSettingsService,
    private val readySession: ReadySession,
    private val isPlaying: Flow<Boolean>,
    private val background: CoroutineContext = Dispatchers.Default,
    private val newId: () -> String = { UUID.randomUUID().toString().take(ID_LENGTH) },
    private val log: (String) -> Unit = { Log.i(TAG, it) },
) : SettingsSync {

    private val rules = SyncRules(SyncedSettingsCodec(settings::isKnownTheme, settings::isKnownThemeMode))

    /** 上一次没成的账号。 */
    private val failing = MutableStateFlow(emptySet<String>())

    /** 一次只和服务器说一件事，要等网络。 */
    private val talking = Mutex()

    /** 读写电视上的设置和进度时拿着，不等网络：换账号要用它，不能被慢的服务器卡住。要两个都拿时先拿 [talking]。 */
    private val changing = Mutex()

    /** 正在用的账号，见 [activate]。拿着 [changing] 时读写。 */
    private var entered: String? = null

    override fun start(scope: CoroutineScope) {
        scope.launch {
            readySession.whileVisible.collectLatest { session ->
                if (session == null) return@collectLatest
                // 换上了这个账号的那一套才开始，见 [activate]
                store.data.map { it.isLoaded(session.key) }.distinctUntilChanged()
                    .collectLatest { if (it) keepSynced(session) }
            }
        }
    }

    override fun status(accountKey: String): Flow<SyncStatus> = combine(store.data, failing) { stored, failing ->
        when (accountKey) {
            !in stored.accounts -> SyncStatus.OFF
            in failing -> SyncStatus.FAILING
            else -> SyncStatus.ON
        }
    }.distinctUntilChanged()

    private suspend fun keepSynced(session: Session) {
        var retryDelay = RETRY_MIN_MS
        var pull = true
        var written = false
        while (true) {
            // 写完过一会儿要读一次，看有没有被另一台同时写的盖掉
            if (written) {
                withTimeoutOrNull(CONFIRM_MS) { awaitWork(session.key, pull) }
            } else {
                awaitWork(
                    session.key,
                    pull,
                )
            }
            var outcome = round(session)
            while (outcome is Round.Failed) {
                log("Settings not synced: ${outcome.error}")
                failing.update { it + session.key }
                if (!outcome.error.isTemporary) return
                delay(retryDelay)
                retryDelay = (retryDelay * 2).coerceAtMost(RETRY_MAX_MS)
                outcome = round(session)
            }
            if (outcome !is Round.Done) return
            failing.update { it - session.key }
            retryDelay = RETRY_MIN_MS
            pull = !outcome.applied
            written = outcome.written
        }
    }

    /** 等到电视上改了设置（停下来 [DEBOUNCE_MS] 之后）；[pull] 表示还要读一次服务器上的，不在播放就可以。 */
    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun awaitWork(accountKey: String, pull: Boolean) {
        val changed = combine(settings.settings(accountKey), store.data) { current, stored ->
            stored.accounts[accountKey]?.let { rules.hasChanges(it.progress, current) } == true
        }.mapLatest { changed ->
            if (changed) delay(DEBOUNCE_MS)
            changed
        }
        combine(changed, isPlaying) { hasChanges, playing -> hasChanges || (pull && !playing) }.first { it }
    }

    private sealed interface Round {
        /** [applied] 为 false 时服务器上的还没换到电视上（正在播放）。 */
        class Done(val written: Boolean, val applied: Boolean) : Round

        class Failed(val error: ServerError) : Round

        /** 关掉了，或者已经换了账号。 */
        data object Off : Round
    }

    /** 读一次服务器，合并，该换的换、该写的写。 */
    private suspend fun round(session: Session): Round = talking.withLock {
        val read = when (val result = service.read(session)) {
            is ServerResult.Success -> result.value
            is ServerResult.Failure -> return@withLock Round.Failed(result.error)
        }
        val server = ServerSettings(read.values)
        val apply = !isPlaying.first()
        val plan = changeLocally {
            val stored = store.data.first()
            val account = stored.accounts[session.key]
            if (account == null || !stored.isLoaded(session.key)) return@changeLocally null
            if (server.isEmpty) {
                // 在另一台电视上清除了
                store.updateData { it.without(session.key) }
                return@changeLocally null
            }
            val current = settings.current(session.key)
            val plan = rules.plan(account.progress, server, current, apply)
            settings.update(session.key, current, plan.settings) { rules.settle(plan, it) }
            store.updateData { it.withProgress(session.key, plan.progress) }
            plan
        } ?: return@withLock Round.Off
        if (plan.changes.isEmpty()) return@withLock Round.Done(written = false, applied = apply)
        when (val saved = service.save(session, read, plan.changes)) {
            is ServerResult.Success -> Round.Done(written = true, applied = apply)
            is ServerResult.Failure -> Round.Failed(saved.error)
        }
    }

    override suspend fun turnOn(session: Session, keep: SettingsSide?): TurnOnResult = withContext(background) {
        talking.withLock {
            when (val result = service.read(session)) {
                is ServerResult.Success -> turnOn(session, result.value, keep)
                is ServerResult.Failure -> TurnOnResult.Failed(result.error)
            }
        }
    }

    private suspend fun turnOn(session: Session, read: ClientSettings, keep: SettingsSide?): TurnOnResult {
        val server = ServerSettings(read.values)
        val before = settings.current(session.key)
        val useServer = server.content.isNotEmpty() && keep != SettingsSide.THIS_TV
        // 用服务器上的：电视上的都当作没改过。用电视上的：每一项都当作改过
        val start = SyncProgress(tv = newId(), synced = if (useServer) rules.encode(before) else null)
        val plan = rules.plan(start, server, before)
        if (useServer && keep == null && !rules.isSame(plan.settings, before)) return TurnOnResult.Choose
        if (plan.changes.isNotEmpty()) {
            val saved = service.save(session, read, plan.changes)
            if (saved is ServerResult.Failure) return TurnOnResult.Failed(saved.error)
            // 服务器说存下了却没有的话，开着也不会同步，现在就说
            when (val check = service.read(session)) {
                is ServerResult.Success -> if (ServerSettings(check.value.values).content.isEmpty()) {
                    return TurnOnResult.Failed(ServerError.UNKNOWN)
                }
                is ServerResult.Failure -> return TurnOnResult.Failed(check.error)
            }
        }
        return changeLocally {
            // 等服务器的时候换了账号：电视上已经是另一个账号的设置，不能再换
            if (entered != session.key) return@changeLocally TurnOnResult.Failed(ServerError.UNKNOWN)
            activateLocked(session.key)
            val current = settings.current(session.key)
            settings.update(session.key, current, rules.settle(plan, current)) { rules.settle(plan, it) }
            failing.update { it - session.key }
            store.updateData {
                it.parked(rules.shared(current))
                    .copy(accounts = it.accounts + (session.key to SyncedAccount(plan.progress)), loaded = session.key)
            }
            TurnOnResult.Done
        }
    }

    override suspend fun turnOff(accountKey: String) {
        changeLocally { store.updateData { it.without(accountKey) } }
    }

    override suspend fun clearServer(session: Session): ServerError? = withContext(background) {
        talking.withLock {
            val error = removeFromServer(session)
            if (error == null) turnOff(session.key)
            error
        }
    }

    private suspend fun removeFromServer(session: Session): ServerError? {
        // 删完再读一次：真的没有了才算清除了
        repeat(2) { attempt ->
            val read = when (val result = service.read(session)) {
                is ServerResult.Success -> result.value
                is ServerResult.Failure -> return result.error
            }
            val keys = read.values.keys.filter { it.startsWith(ServerSettings.PREFIX) }
            if (keys.isEmpty()) return null
            if (attempt > 0) return ServerError.UNKNOWN
            val saved = service.save(session, read, keys.associateWith { null })
            if (saved is ServerResult.Failure) return saved.error
        }
        return null
    }

    override suspend fun activate(accountKey: String) = withContext(background) {
        changeLocally {
            entered = accountKey
            activateLocked(accountKey)
        }
    }

    private suspend fun activateLocked(accountKey: String) {
        val stored = store.data.first()
        val target = accountKey.takeIf { it in stored.accounts }
        if (stored.loaded == target && !stored.switching) return
        val current = settings.current(accountKey)
        val switching =
            (if (stored.switching) stored else stored.parked(rules.shared(current))).copy(
                loaded = target,
                switching = true,
            )
        store.updateData { switching }
        val shared = if (target == null) switching.own else switching.accounts.getValue(target).shared
        if (shared != null) settings.update(accountKey, current, rules.withShared(current, shared))
        store.updateData { it.copy(switching = false) }
    }

    override suspend fun forget(accountKey: String, isLast: Boolean) = changeLocally {
        store.updateData { stored ->
            when {
                // 别的账号用的是电视自己的那一套，进入时换回来
                stored.loaded == accountKey && !isLast -> stored.copy(accounts = stored.accounts - accountKey)
                else -> stored.without(accountKey)
            }
        }
        Unit
    }

    /** 几处存储要一起改完，换了账号、离开了页面也不停在一半。 */
    private suspend fun <T> changeLocally(block: suspend () -> T): T =
        changing.withLock { withContext(NonCancellable) { block() } }

    internal companion object {
        private const val TAG = "SettingsSync"
        private const val ID_LENGTH = 8

        /** 改了设置后等这么久再写，连着改几项时只写一次。 */
        const val DEBOUNCE_MS = 3_000L

        /** 写完过这么久再读一次。 */
        const val CONFIRM_MS = 15_000L
        const val RETRY_MIN_MS = 15_000L
        const val RETRY_MAX_MS = 5 * 60_000L
    }
}
