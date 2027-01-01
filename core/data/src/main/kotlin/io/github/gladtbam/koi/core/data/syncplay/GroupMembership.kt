package io.github.gladtbam.koi.core.data.syncplay

import io.github.gladtbam.koi.core.data.syncplay.SyncPlay.Companion.LEAVE_RETRY_MAX_MS
import io.github.gladtbam.koi.core.data.syncplay.SyncPlay.Companion.LEAVE_RETRY_MIN_MS
import io.github.gladtbam.koi.core.data.syncplay.SyncPlay.Companion.MEMBERSHIP_RETRY_MS
import io.github.gladtbam.koi.core.data.syncplay.SyncPlay.Companion.MEMBERSHIP_TRIES
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.SyncPlayEvent
import io.github.gladtbam.koi.core.model.SyncPlayService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 让服务器和 [SyncPlay] 对“这台设备在不在组里”的看法一致：刚连上时离开上次没来得及离开的组，
 * 断线又连上后问一下还在不在，被算作走了就重新加入。用户自己离开了的不再加回去。
 */
internal class GroupMembership(
    private val service: SyncPlayService,
    private val state: () -> SyncPlayState,
    private val clock: ServerClock,
    /** 断线又连上，延迟报到了。 */
    private val onReconnected: () -> Unit,
    /** 重新加入不了，算离开了。 */
    private val onLost: () -> Unit,
) {
    @Volatile
    private var staleJob: Job? = null

    /** 正在问还在不在组里，或者正在重新加入。 */
    @Volatile
    private var confirmJob: Job? = null

    /** 重新加入的请求发出去了，还不知道结果。 */
    @Volatile
    var isRejoining = false
        private set

    /** 用户离开了组，没有再加入别的：之后到的“加入了”是离开前发出的那次重新加入，不算。 */
    @Volatile
    var hasLeft = false
        private set

    /** 组不用等这台设备（见 [SyncPlay.setIgnoreWait]）。服务器不记得，重新加入后要再说一次。 */
    @Volatile
    var ignoresWait = false

    private val inGroup get() = state() as? SyncPlayState.InGroup

    fun start(connection: CoroutineScope, session: Session) {
        staleJob = connection.launch { leaveStaleGroup(session) }
    }

    fun stop() {
        staleJob?.cancel()
        confirmJob?.cancel()
    }

    /**
     * Koi 被关掉（崩溃、更新）时来不及离开组，服务器可能还把这台设备算在组里，组会一直等它：
     * 这里自己不在组里，就先离开一次。本来就不在组里时服务器回 403，不用管。
     * 电视刚唤醒时网络可能还没好，没送到就过一会儿再试。
     */
    private suspend fun leaveStaleGroup(session: Session) {
        var pause = LEAVE_RETRY_MIN_MS
        while (inGroup == null) {
            val result = service.leaveGroup(session)
            if (result !is ServerResult.Failure || !result.error.isUnreachable) return
            delay(pause)
            pause = (pause * 2).coerceAtMost(LEAVE_RETRY_MAX_MS)
        }
    }

    /**
     * 断线后重新连上了，自己还当作在组里，服务器却可能已经把这台设备算作走了，播放、跳转都没人理。报一次延迟，
     * 不在组里时服务器会回 [SyncPlayEvent.NotInGroup]。服务器刚起来时还答不上来，过一会儿再报。
     */
    fun confirm(connection: CoroutineScope, session: Session) = replaceJob(connection) {
        repeat(MEMBERSHIP_TRIES) {
            if (inGroup == null) return@replaceJob
            if (service.ping(session, clock.pingMillis) is ServerResult.Success) {
                if (ignoresWait) service.setIgnoreWait(session, true)
                return@replaceJob onReconnected()
            }
            delay(MEMBERSHIP_RETRY_MS)
        }
    }

    /**
     * 服务器说这台设备不在组里：断线时它被算作走了。组还在就重新加入，服务器会把播放列表和进度重新发来；
     * 组没有了（[SyncPlayEvent.GroupGone]，服务器重启过也是）或者不让加入，就算离开了。网络还不稳时多试几次。
     */
    fun rejoin(connection: CoroutineScope, session: Session) = replaceJob(connection) {
        isRejoining = inGroup != null
        repeat(MEMBERSHIP_TRIES) {
            // 没收到回答、其实加入了的，isRejoining 已经变了
            val group = inGroup?.group?.takeIf { isRejoining } ?: return@replaceJob
            val result = service.joinGroup(session, group.id)
            if (result !is ServerResult.Failure) return@replaceJob
            if (!result.error.isUnreachable) return@replaceJob onLost()
            delay(MEMBERSHIP_RETRY_MS)
        }
        if (isRejoining) onLost()
    }

    private fun replaceJob(connection: CoroutineScope, block: suspend () -> Unit) {
        confirmJob?.cancel()
        if (!hasLeft) confirmJob = connection.launch { block() }
    }

    /** 服务器让这台设备进了组。 */
    fun onJoined() {
        isRejoining = false
    }

    /** 不在组里了。 */
    fun onOut() {
        isRejoining = false
        ignoresWait = false
    }

    /** 用户自己要离开：正在重新加入的停下。 */
    fun onLeaving() {
        hasLeft = true
        confirmJob?.cancel()
    }

    /** 用户自己要进组了：[leaveStaleGroup] 还在重试的话停下，不然会把刚进的组也退掉。 */
    suspend fun onEntering() {
        hasLeft = false
        confirmJob?.cancel()
        staleJob?.cancelAndJoin()
    }
}
