package io.github.gladtbam.koi.core.data.syncplay

import android.util.Log
import io.github.gladtbam.koi.core.data.ApplicationScope
import io.github.gladtbam.koi.core.data.ReadySession
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.model.PlaybackRequest
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.SyncPlayAccess
import io.github.gladtbam.koi.core.model.SyncPlayCommand
import io.github.gladtbam.koi.core.model.SyncPlayEvent
import io.github.gladtbam.koi.core.model.SyncPlayGroup
import io.github.gladtbam.koi.core.model.SyncPlayQueue
import io.github.gladtbam.koi.core.model.SyncPlayQueueItem
import io.github.gladtbam.koi.core.model.SyncPlayQueueReason
import io.github.gladtbam.koi.core.model.SyncPlayService
import java.time.Instant
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 这台设备在不在一起看的组里。 */
sealed interface SyncPlayState {
    data object Off : SyncPlayState

    /** 在组 [group] 里。[queue] 是组的播放列表，还没开始播时为 null。 */
    data class InGroup(val group: SyncPlayGroup, val queue: SyncPlayQueue? = null) : SyncPlayState
}

/** 要提示给用户的事。 */
sealed interface SyncPlayNotice {
    data class Joined(val groupName: String) : SyncPlayNotice

    data object Left : SyncPlayNotice

    data class UserJoined(val userName: String) : SyncPlayNotice

    data class UserLeft(val userName: String) : SyncPlayNotice

    data object GroupGone : SyncPlayNotice

    data object LibraryAccessDenied : SyncPlayNotice
}

/** 交给播放页的事：换成播放列表里的一项，或者在某个时间播放、暂停、跳转、停止。 */
sealed interface GroupPlayerEvent {
    /** [toNext] 是往后换了一项，不是往回换、另外选了一集。 */
    data class Load(val item: SyncPlayQueueItem, val startPositionMillis: Long, val toNext: Boolean = false) :
        GroupPlayerEvent

    data class Command(val command: SyncPlayCommand) : GroupPlayerEvent
}

/**
 * 一起看（Jellyfin 的 SyncPlay）。和手机遥控一样，Koi 在前台、有登录的账号时接收服务器的消息；
 * 退到后台一会儿后断开，这时如果在组里就先离开，免得组一直等这台设备。
 *
 * 在组里时，播放、暂停、跳转、换集都先告诉服务器，等服务器让组里每个人在同一时刻执行（[playerEvents]）；
 * 本地只有暂停立即生效，按下去马上有反应。组开始播一项时没有播放页，就由应用打开播放页（[playRequests]）。
 *
 * 加入组后先按 NTP 的方式量服务器时钟（[clock]），量到之前收到的指令留着最后一条，量到后再交给播放页。
 */
@Singleton
class SyncPlay internal constructor(
    private val readySession: ReadySession,
    private val activeSession: Flow<Session?>,
    private val service: SyncPlayService,
    private val scope: CoroutineScope,
    val clock: ServerClock,
    private val log: (String) -> Unit,
) {

    @Inject
    constructor(
        readySession: ReadySession,
        sessions: SessionRepository,
        service: SyncPlayService,
        @ApplicationScope scope: CoroutineScope,
        clock: ServerClock,
    ) : this(readySession, sessions.activeSession, service, scope, clock, { Log.w(TAG, it) })

    private val attachedPlayers = MutableStateFlow(0)
    private val _access = MutableStateFlow(SyncPlayAccess.NONE)
    private val _state = MutableStateFlow<SyncPlayState>(SyncPlayState.Off)
    private val _notices = MutableSharedFlow<SyncPlayNotice>(extraBufferCapacity = BUFFER)
    private val _playRequests = MutableSharedFlow<PlaybackRequest>(extraBufferCapacity = BUFFER)
    private val toPlayer = MutableSharedFlow<GroupPlayerEvent>(extraBufferCapacity = BUFFER)

    /** 正在接收消息的会话；发请求都用它。 */
    @Volatile
    private var session: Session? = null

    /** 正在运行的 [leaveStaleGroup]。 */
    @Volatile
    private var staleGroupJob: Job? = null

    /** 加入组的时间（服务器时间），比它早发出的指令是上一次加入时的，丢掉。 */
    @Volatile
    private var joinedAt: Instant? = null

    /** 时钟还没量到时收到的最后一条指令。量时钟和收指令不在同一个线程上，取和放都要一次完成。 */
    private val pendingCommand = AtomicReference<SyncPlayCommand?>(null)

    /** 当前账号能不能用一起看；Emby 和没有权限的账号是 NONE，入口不显示。 */
    val access: StateFlow<SyncPlayAccess> = _access.asStateFlow()

    val state: StateFlow<SyncPlayState> = _state.asStateFlow()

    val notices: SharedFlow<SyncPlayNotice> = _notices.asSharedFlow()

    /** 组开始播一项、而没有播放页时，应用据此打开播放页。 */
    val playRequests: SharedFlow<PlaybackRequest> = _playRequests.asSharedFlow()

    /** 播放页收集它来跟着组播放；收集期间算作有播放页。 */
    fun playerEvents(): Flow<GroupPlayerEvent> = toPlayer
        .onSubscription { attachedPlayers.update { it + 1 } }
        .onCompletion { attachedPlayers.update { it - 1 } }

    /** 应用启动时调用。 */
    fun start() {
        scope.launch {
            readySession.whileVisible.collectLatest { current ->
                if (current == null) _access.value = SyncPlayAccess.NONE else follow(current)
            }
        }
    }

    /** 权限存在会话里，打开 Koi 时和转码权限一起读，变了会跟着变。没有权限了就断开。 */
    private suspend fun follow(current: Session) = coroutineScope {
        val access =
            activeSession.map { it?.takeIf { session -> session.key == current.key }?.syncPlay ?: SyncPlayAccess.NONE }
        launch { access.collect { _access.value = it } }
        access.map {
            it != SyncPlayAccess.NONE
        }.distinctUntilChanged().collectLatest { allowed -> if (allowed) connect(current) }
    }

    private suspend fun connect(current: Session) {
        session = current
        try {
            coroutineScope {
                val staleGroup = launch { leaveStaleGroup(current) }
                staleGroupJob = staleGroup
                val clockJob = launch { keepClockInSync(current) }
                var membership: Job? = null
                service.events(current).collect { event ->
                    if (event == SyncPlayEvent.Connected) {
                        membership?.cancel()
                        membership = launch { confirmMembership(current) }
                    } else {
                        onEvent(event)
                    }
                }
                // 事件流自己结束了（令牌失效、服务器断开）：这几个循环不会自己停，不停的话走不到下面离开组
                clockJob.cancel()
                staleGroup.cancel()
                membership?.cancel()
            }
        } finally {
            // 断开时还在组里：离开，免得组一直等这台设备
            withContext(NonCancellable) {
                if (_state.value is SyncPlayState.InGroup) {
                    service.leaveGroup(current)
                    leftGroup()
                }
            }
            if (session == current) session = null
        }
    }

    /**
     * Koi 被关掉（崩溃、更新）时来不及离开组，服务器可能还把这台设备算在组里，组会一直等它：
     * 这里自己不在组里，就先离开一次。本来就不在组里时服务器回 403，不用管。
     * 电视刚唤醒时网络可能还没好，没送到就过一会儿再试。
     */
    private suspend fun leaveStaleGroup(current: Session) {
        var pause = LEAVE_RETRY_MIN_MS
        while (_state.value !is SyncPlayState.InGroup) {
            val result = service.leaveGroup(current)
            if (result !is ServerResult.Failure || !result.error.isUnreachable) return
            delay(pause)
            pause = (pause * 2).coerceAtMost(LEAVE_RETRY_MAX_MS)
        }
    }

    /**
     * 断线后重新连上了，自己还当作在组里：服务器重启过的话，组已经没有了，播放、跳转都没人理。报一次延迟，
     * 不在组里时服务器会回 [SyncPlayEvent.Left]。服务器刚起来时还答不上来，过一会儿再报。
     */
    private suspend fun confirmMembership(current: Session) {
        repeat(MEMBERSHIP_TRIES) {
            if (_state.value !is SyncPlayState.InGroup) return
            if (service.ping(current, clock.pingMillis) is ServerResult.Success) return
            delay(MEMBERSHIP_RETRY_MS)
        }
    }

    /** 自己要进组了：[leaveStaleGroup] 还在重试的话停下，不然会把刚进的组也退掉。 */
    private suspend fun sessionToEnterGroup(): Session? = session?.also { staleGroupJob?.cancelAndJoin() }

    /** 在组里时量服务器时钟：刚加入时连量几次，之后每分钟一次；每次量完把延迟报给服务器。 */
    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun keepClockInSync(current: Session) {
        _state.map { it is SyncPlayState.InGroup }.distinctUntilChanged().collectLatest { inGroup ->
            if (!inGroup) return@collectLatest
            clock.reset()
            var measured = 0
            while (true) {
                measureClock(current)
                measured++
                delay(if (measured < GREEDY_SAMPLES) GREEDY_INTERVAL_MS else STEADY_INTERVAL_MS)
            }
        }
    }

    private suspend fun measureClock(current: Session) {
        val sent = clock.now()
        val result = service.serverClock(current)
        val received = clock.now()
        if (result !is ServerResult.Success) return
        clock.add(sent, result.value, received)
        if (_state.value is SyncPlayState.InGroup) service.ping(current, clock.pingMillis)
        pendingCommand.getAndSet(null)?.let(::deliver)
    }

    internal fun onEvent(event: SyncPlayEvent) {
        when (event) {
            SyncPlayEvent.Connected -> Unit
            is SyncPlayEvent.Joined -> {
                joinedAt = event.at
                pendingCommand.set(null)
                _state.value = SyncPlayState.InGroup(event.group)
                _notices.tryEmit(SyncPlayNotice.Joined(event.group.name))
            }
            SyncPlayEvent.Left -> if (_state.value is SyncPlayState.InGroup) {
                leftGroup()
                _notices.tryEmit(SyncPlayNotice.Left)
            }
            SyncPlayEvent.GroupGone -> _notices.tryEmit(SyncPlayNotice.GroupGone)
            SyncPlayEvent.LibraryAccessDenied -> _notices.tryEmit(SyncPlayNotice.LibraryAccessDenied)
            is SyncPlayEvent.UserJoined -> {
                // 服务器的成员名单里同一个用户只出现一次（同一账号的几台设备算一个），这里也一样
                updateGroup {
                    if (event.userName in it.participants) {
                        it
                    } else {
                        it.copy(participants = it.participants + event.userName)
                    }
                }
                _notices.tryEmit(SyncPlayNotice.UserJoined(event.userName))
            }
            is SyncPlayEvent.UserLeft -> {
                updateGroup { group ->
                    val index = group.participants.indexOf(event.userName)
                    if (index < 0) {
                        group
                    } else {
                        group.copy(participants = group.participants.filterIndexed { i, _ -> i != index })
                    }
                }
                _notices.tryEmit(SyncPlayNotice.UserLeft(event.userName))
            }
            is SyncPlayEvent.StateChanged -> updateGroup { it.copy(state = event.state) }
            is SyncPlayEvent.QueueChanged -> onQueue(event.queue)
            is SyncPlayEvent.Command -> onCommand(event.command)
        }
    }

    private fun onQueue(queue: SyncPlayQueue) {
        val inGroup = _state.value as? SyncPlayState.InGroup ?: return
        val previous = inGroup.queue
        // 晚到的旧列表不用
        if (previous != null && !queue.lastUpdate.isAfter(previous.lastUpdate)) return
        _state.value = inGroup.copy(queue = queue)
        val current = queue.current ?: return
        val reload = when (queue.reason) {
            SyncPlayQueueReason.NEW_PLAYLIST,
            SyncPlayQueueReason.SET_CURRENT_ITEM,
            SyncPlayQueueReason.NEXT_ITEM,
            SyncPlayQueueReason.PREVIOUS_ITEM,
            -> true
            SyncPlayQueueReason.REMOVE_ITEMS -> previous?.current?.playlistItemId != current.playlistItemId
            SyncPlayQueueReason.OTHER -> false
        }
        if (!reload) return
        if (attachedPlayers.value > 0) {
            val toNext = queue.reason == SyncPlayQueueReason.NEXT_ITEM
            toPlayer.tryEmit(GroupPlayerEvent.Load(current, queue.startPositionMillis, toNext))
        } else {
            _playRequests.tryEmit(
                PlaybackRequest(
                    itemId = current.itemId,
                    startPositionMillis = queue.startPositionMillis,
                    exactPosition = true,
                ),
            )
        }
    }

    private fun onCommand(command: SyncPlayCommand) {
        if (_state.value !is SyncPlayState.InGroup) return
        if (joinedAt?.let { command.emittedAt.isBefore(it) } == true) return
        if (!clock.hasSample) {
            pendingCommand.set(command)
            // 量时钟可能就在刚才量完、取走了等着的命令：那就不用等下一次了
            if (clock.hasSample) pendingCommand.getAndSet(null)?.let(::deliver)
            return
        }
        deliver(command)
    }

    private fun deliver(command: SyncPlayCommand) {
        if (attachedPlayers.value > 0) toPlayer.tryEmit(GroupPlayerEvent.Command(command))
    }

    private fun leftGroup() {
        _state.value = SyncPlayState.Off
        joinedAt = null
        pendingCommand.set(null)
        clock.reset()
    }

    private fun updateGroup(transform: (SyncPlayGroup) -> SyncPlayGroup) =
        _state.update { if (it is SyncPlayState.InGroup) it.copy(group = transform(it.group)) else it }

    // ---- 用户的操作 ----

    suspend fun groups(): ServerResult<List<SyncPlayGroup>> =
        session?.let { service.groups(it) } ?: ServerResult.Failure(ServerError.NOT_SUPPORTED)

    suspend fun create(name: String): ServerResult<Unit> =
        sessionToEnterGroup()?.let { service.createGroup(it, name) } ?: ServerResult.Failure(ServerError.NOT_SUPPORTED)

    suspend fun join(groupId: String): ServerResult<Unit> =
        sessionToEnterGroup()?.let { service.joinGroup(it, groupId) } ?: ServerResult.Failure(ServerError.NOT_SUPPORTED)

    /** 离开组。服务器那边失败了也当作离开了：不再跟着组播放。 */
    suspend fun leave(): ServerResult<Unit> {
        val current = session ?: return ServerResult.Failure(ServerError.NOT_SUPPORTED)
        val result = service.leaveGroup(current)
        if (_state.value is SyncPlayState.InGroup) leftGroup()
        return result
    }

    /**
     * 睡眠定时到了：马上不再跟着组，组这时换下一项也不会又打开播放页；再告诉服务器离开了。其他人照常接着看。
     */
    fun leaveNow() {
        val current = session ?: return
        if (_state.value !is SyncPlayState.InGroup) return
        leftGroup()
        scope.launch {
            val result = service.leaveGroup(current)
            if (result is ServerResult.Failure) log("离开一起看的组失败：${result.error}")
        }
    }

    /** 在组里时让整个组从 [request] 开始播，返回 true；不在组里返回 false，由调用方自己打开播放页。 */
    fun playInGroup(request: PlaybackRequest): Boolean {
        if (_state.value !is SyncPlayState.InGroup) return false
        send { service.play(it, request.itemId, request.startPositionMillis) }
        return true
    }

    fun pause() = send { service.pause(it) }

    /** [onFailed] 在没送到、服务器不答应时调用：组反正不会动，由播放页自己播放。不一定在主线程上。 */
    fun unpause(onFailed: () -> Unit = {}) = send(onFailed) { service.unpause(it) }

    /** [onFailed] 同 [unpause]。 */
    fun seek(positionMillis: Long, onFailed: () -> Unit = {}) = send(onFailed) { service.seek(it, positionMillis) }

    /** 播放列表里有下一项时让组换到下一项，返回 true。 */
    fun next(): Boolean {
        val queue = (_state.value as? SyncPlayState.InGroup)?.queue ?: return false
        val current = queue.current ?: return false
        if (!queue.hasNext) return false
        send { service.nextItem(it, current.playlistItemId) }
        return true
    }

    fun previous(): Boolean {
        val queue = (_state.value as? SyncPlayState.InGroup)?.queue ?: return false
        val current = queue.current ?: return false
        if (!queue.hasPrevious) return false
        send { service.previousItem(it, current.playlistItemId) }
        return true
    }

    fun buffering(playlistItemId: String, positionMillis: Long, isPlaying: Boolean) =
        send { service.buffering(it, clock.serverNow(), positionMillis, isPlaying, playlistItemId) }

    fun ready(playlistItemId: String, positionMillis: Long, isPlaying: Boolean) =
        send { service.ready(it, clock.serverNow(), positionMillis, isPlaying, playlistItemId) }

    /** 播放页开始跟着组播放时为 false；退出播放页、还留在组里时为 true，组不用等这台设备。 */
    fun setIgnoreWait(ignore: Boolean) = send { service.setIgnoreWait(it, ignore) }

    private fun send(onFailed: () -> Unit = {}, request: suspend (Session) -> ServerResult<Unit>) {
        if (_state.value !is SyncPlayState.InGroup) return
        val current = session ?: return
        scope.launch {
            val result = request(current)
            if (result is ServerResult.Failure) {
                log("一起看的请求失败：${result.error}")
                onFailed()
            }
        }
    }

    internal companion object {
        private const val TAG = "SyncPlay"
        const val GREEDY_SAMPLES = 4
        const val GREEDY_INTERVAL_MS = 1_000L
        const val STEADY_INTERVAL_MS = 60_000L
        const val LEAVE_RETRY_MIN_MS = 5_000L
        const val LEAVE_RETRY_MAX_MS = 5 * 60_000L
        const val MEMBERSHIP_RETRY_MS = 2_000L
        private const val MEMBERSHIP_TRIES = 30
        private const val BUFFER = 16
    }
}
