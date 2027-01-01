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
import io.github.gladtbam.koi.core.model.SyncPlayQueueReason
import io.github.gladtbam.koi.core.model.SyncPlayService
import java.time.Instant
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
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

    private val clockSync = ClockSync(service, clock) { pendingCommand.getAndSet(null)?.let(::deliver) }
    private val membership = GroupMembership(
        service,
        state = { _state.value },
        clock,
        onReconnected = { if (attachedPlayers.value > 0) toPlayer.tryEmit(GroupPlayerEvent.Reconnected) },
        onLost = { onEvent(SyncPlayEvent.Left) },
    )
    private val attachedPlayers = MutableStateFlow(0)
    private val _access = MutableStateFlow(SyncPlayAccess.NONE)
    private val _state = MutableStateFlow<SyncPlayState>(SyncPlayState.Off)
    private val _notices = MutableSharedFlow<SyncPlayNotice>(extraBufferCapacity = BUFFER)
    private val _playRequests = MutableSharedFlow<PlaybackRequest>(extraBufferCapacity = BUFFER)
    private val toPlayer = MutableSharedFlow<GroupPlayerEvent>(extraBufferCapacity = BUFFER)

    /** 正在接收消息的会话；发请求都用它。 */
    @Volatile
    private var session: Session? = null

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
                membership.start(this, current)
                val clockJob = launch { clockSync.run(current, _state.map { it is SyncPlayState.InGroup }) }
                service.events(current).collect { event ->
                    when (event) {
                        SyncPlayEvent.Connected -> membership.confirm(this, current)
                        SyncPlayEvent.NotInGroup -> membership.rejoin(this, current)
                        else -> onEvent(event)
                    }
                }
                // 事件流自己结束了（令牌失效、服务器断开）：这几个循环不会自己停，不停的话走不到下面离开组
                clockJob.cancel()
                membership.stop()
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

    internal fun onEvent(event: SyncPlayEvent) {
        when (event) {
            SyncPlayEvent.Connected, SyncPlayEvent.NotInGroup -> Unit
            is SyncPlayEvent.Joined -> onJoined(event)
            SyncPlayEvent.Left -> if (_state.value is SyncPlayState.InGroup) {
                leftGroup()
                _notices.tryEmit(SyncPlayNotice.Left)
            }
            SyncPlayEvent.GroupGone -> {
                // 在组里时只有重新加入会遇到
                if (_state.value is SyncPlayState.InGroup) leftGroup()
                _notices.tryEmit(SyncPlayNotice.GroupGone)
            }
            SyncPlayEvent.LibraryAccessDenied -> {
                _notices.tryEmit(SyncPlayNotice.LibraryAccessDenied)
                // 断线时组换成了这个账号不能看的，没能重新加入
                if (membership.isRejoining) onEvent(SyncPlayEvent.Left)
            }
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

    private fun onJoined(event: SyncPlayEvent.Joined) {
        if (membership.hasLeft) {
            session?.let { scope.launch { service.leaveGroup(it) } }
            return
        }
        membership.onJoined()
        joinedAt = event.at
        pendingCommand.set(null)
        // 重新加入时用户没在跟着看：留着原来的播放列表，组没有换别的就不打开播放页，也让组不用等
        val kept = (_state.value as? SyncPlayState.InGroup)?.queue?.takeIf { membership.ignoresWait }
        _state.value = SyncPlayState.InGroup(event.group, kept)
        if (membership.ignoresWait) setIgnoreWait(true)
        _notices.tryEmit(SyncPlayNotice.Joined(event.group.name))
    }

    private fun onQueue(queue: SyncPlayQueue) {
        val inGroup = _state.value as? SyncPlayState.InGroup ?: return
        val previous = inGroup.queue
        // 晚到的旧列表不用
        if (previous != null && !queue.lastUpdate.isAfter(previous.lastUpdate)) return
        _state.value = inGroup.copy(queue = queue)
        val current = queue.current ?: return
        val sameItem = previous?.current?.playlistItemId == current.playlistItemId
        val reload = when (queue.reason) {
            SyncPlayQueueReason.NEW_PLAYLIST -> !(sameItem && membership.ignoresWait)
            SyncPlayQueueReason.SET_CURRENT_ITEM,
            SyncPlayQueueReason.NEXT_ITEM,
            SyncPlayQueueReason.PREVIOUS_ITEM,
            -> true
            SyncPlayQueueReason.REMOVE_ITEMS -> !sameItem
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
        membership.onOut()
        joinedAt = null
        pendingCommand.set(null)
        clock.reset()
    }

    private fun updateGroup(transform: (SyncPlayGroup) -> SyncPlayGroup) =
        _state.update { if (it is SyncPlayState.InGroup) it.copy(group = transform(it.group)) else it }

    // ---- 用户的操作 ----

    private suspend fun sessionToEnterGroup(): Session? = session?.also { membership.onEntering() }

    suspend fun groups(): ServerResult<List<SyncPlayGroup>> =
        session?.let { service.groups(it) } ?: ServerResult.Failure(ServerError.NOT_SUPPORTED)

    suspend fun create(name: String): ServerResult<Unit> =
        sessionToEnterGroup()?.let { service.createGroup(it, name) } ?: ServerResult.Failure(ServerError.NOT_SUPPORTED)

    suspend fun join(groupId: String): ServerResult<Unit> =
        sessionToEnterGroup()?.let { service.joinGroup(it, groupId) } ?: ServerResult.Failure(ServerError.NOT_SUPPORTED)

    /** 离开组。服务器那边失败了也当作离开了：不再跟着组播放。 */
    suspend fun leave(): ServerResult<Unit> {
        val current = session ?: return ServerResult.Failure(ServerError.NOT_SUPPORTED)
        membership.onLeaving()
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
        membership.onLeaving()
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

    fun unpause() = send { service.unpause(it) }

    fun seek(positionMillis: Long) = send { service.seek(it, positionMillis) }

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
    fun setIgnoreWait(ignore: Boolean): Deferred<Boolean> {
        if (_state.value is SyncPlayState.InGroup) membership.ignoresWait = ignore
        return send { service.setIgnoreWait(it, ignore) }
    }

    /** 结果是 true 表示送到了，服务器也答应；false 时组反正不会动。 */
    private fun send(request: suspend (Session) -> ServerResult<Unit>): Deferred<Boolean> {
        val current = session?.takeIf { _state.value is SyncPlayState.InGroup } ?: return CompletableDeferred(false)
        return scope.async {
            val result = request(current)
            if (result is ServerResult.Failure) log("一起看的请求失败：${result.error}")
            result is ServerResult.Success
        }
    }

    internal companion object {
        private const val TAG = "SyncPlay"
        const val LEAVE_RETRY_MIN_MS = 5_000L
        const val LEAVE_RETRY_MAX_MS = 5 * 60_000L
        const val MEMBERSHIP_RETRY_MS = 2_000L
        const val MEMBERSHIP_TRIES = 30
        private const val BUFFER = 16
    }
}
