package io.github.gladtbam.koi.core.data.remote

import android.os.SystemClock
import io.github.gladtbam.koi.core.data.CollectionIndex
import io.github.gladtbam.koi.core.data.MediaLibraries
import io.github.gladtbam.koi.core.data.PlaybackEvents
import io.github.gladtbam.koi.core.data.ReadySession
import io.github.gladtbam.koi.core.data.anyPlayback
import io.github.gladtbam.koi.core.data.dlna.CastReceiver
import io.github.gladtbam.koi.core.model.MediaLibrary
import io.github.gladtbam.koi.core.model.ServerChange
import io.github.gladtbam.koi.core.model.Session
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 让页面跟上别处引起的变化：在别的设备上看完、收藏了什么，媒体库里多了、少了什么（[RemoteControl.serverChanges]）。
 * 受影响的缓存马上丢掉，页面攒到合适的时候才在后台刷新一次，什么时候见 [RefreshPlan]。
 *
 * 离开 Koi 一阵子后连接会断，断着的时候变了什么服务器不会补发，所以回来时和断线重连后都当作变了。
 */
@Singleton
class ServerChanges internal constructor(
    private val readySession: ReadySession,
    private val remoteControl: RemoteControl,
    private val isPlaying: Flow<Boolean>,
    private val events: PlaybackEvents,
    private val mediaLibraries: MediaLibraries,
    private val collectionIndex: CollectionIndex,
    private val elapsedMillis: () -> Long,
) {
    @Inject
    constructor(
        readySession: ReadySession,
        remoteControl: RemoteControl,
        castReceiver: CastReceiver,
        events: PlaybackEvents,
        mediaLibraries: MediaLibraries,
        collectionIndex: CollectionIndex,
    ) : this(
        readySession,
        remoteControl,
        anyPlayback(remoteControl, castReceiver),
        events,
        mediaLibraries,
        collectionIndex,
        SystemClock::elapsedRealtime,
    )

    private val plan = MutableStateFlow(RefreshPlan())

    /** 最近一次知道的媒体库；缓存丢掉以后，认变化在哪种媒体库里还要用。 */
    private var libraries = emptyList<MediaLibrary>()

    /** 应用启动时调用。 */
    fun start(scope: CoroutineScope) {
        scope.launch { watchServer() }
        scope.launch { events.userDataChanged.collect { plan.update { it.onOwnChange(elapsedMillis()) } } }
        scope.launch {
            combine(isPlaying, events.changing) { playing, changing -> playing || changing }
                .distinctUntilChanged()
                .collect { held -> plan.update { it.hold(held, elapsedMillis()) } }
        }
        scope.launch { plan.map { it.dueAt }.distinctUntilChanged().collectLatest(::refreshAt) }
    }

    private suspend fun refreshAt(due: Long?) {
        delay((due ?: return) - elapsedMillis())
        // 就在这时用户自己改了什么、或者开始播放了，就不用发了
        val before = plan.getAndUpdate { if (it.dueAt == null) it else it.onRefreshed(elapsedMillis()) }
        if (before.dueAt != null) events.onServerChanged()
    }

    private suspend fun watchServer() {
        var account: String? = null
        readySession.whileVisible.collectLatest { session ->
            if (session == null) {
                // 离开 Koi 或者连不上了：再连上时总要刷新一次，攒着的不用了
                plan.update { it.copy(pending = null) }
                return@collectLatest
            }
            val returned = session.key == account
            if (returned) {
                // 电视刚唤醒时网络可能还没好：一连上就刷新，连不上（比如代理不放行 WebSocket）时过一会儿也刷新
                missed(session, RETURN_WAIT_MS, gapMs = 0)
            } else {
                // 刚打开 Koi 或者换了账号，页面都是刚读的
                account = session.key
                libraries = emptyList()
                plan.update { it.copy(pending = null) }
            }
            watch(session, returned)
        }
    }

    private suspend fun watch(session: Session, returned: Boolean) {
        val openedAt = elapsedMillis()
        var connected = false
        remoteControl.serverChanges.collect { change ->
            when (change) {
                ServerChange.Connected -> {
                    if (returned && !connected) {
                        missed(session, quietMs = 0, gapMs = 0)
                    } else if (connected || elapsedMillis() - openedAt >= CONNECT_MS) {
                        // 断线重连，或者打开 Koi 后很久才连上。打开后马上连上的不算，页面也是这时候读的。
                        // 有的代理每隔一会儿就断开一次，不能每次都马上刷新
                        missed(session, QUIET_MS, LIBRARY_GAP_MS)
                    }
                    connected = true
                }
                ServerChange.UserDataChanged -> plan.update { it.onUserDataChanged(elapsedMillis()) }
                is ServerChange.LibraryChanged -> {
                    dropLibraries(session)
                    collectionIndex.onLibraryChanged(session, change, libraries)
                    plan.update { it.add(elapsedMillis(), QUIET_MS, LIBRARY_GAP_MS) }
                }
                // 恢复后会重新连上
                is ServerChange.GoingDown -> Unit
            }
        }
    }

    /** 有一阵子没连着，可能漏了什么。合集的索引重建一次很慢，等它自己过期。 */
    private suspend fun missed(session: Session, quietMs: Long, gapMs: Long) {
        dropLibraries(session)
        plan.update { it.add(elapsedMillis(), quietMs, gapMs) }
    }

    private suspend fun dropLibraries(session: Session) {
        mediaLibraries.drop(session)?.let { libraries = it }
    }

    internal companion object {
        /** 安静这么久才刷新：标记一整部剧、扫描媒体库时会连着来好几条。 */
        const val QUIET_MS = 3_000L

        /** 一直不安静时最多攒这么久。 */
        const val MAX_WAIT_MS = 30_000L

        /** 离上一次刷新至少隔这么久。扫描可能要几个小时，首页刷新一次有十来个请求，盒子和服务器都可能很弱。 */
        const val LIBRARY_GAP_MS = 2 * 60_000L
        const val USER_DATA_GAP_MS = 30_000L

        /** 播放页刚关、改动刚存下时再等一下：接下来多半就是它自己引起的刷新，有它就够了。 */
        const val SETTLE_MS = 2_000L

        /** 自己的改动存下后，服务器过一小会儿才把它发回来。 */
        const val ECHO_MS = 5_000L

        /** 打开 Koi 后多久还没连上，就当作连上之前可能漏了什么。 */
        const val CONNECT_MS = 10_000L

        /** 离开一阵子再回来时，等连上服务器最多等这么久。 */
        const val RETURN_WAIT_MS = 5_000L
    }
}

/**
 * 什么时候让页面刷新，时间都是开机以来的毫秒数。
 *
 * - 安静一会儿才刷新，两次之间隔开一段时间，见 [ServerChanges] 里的几个常量。
 * - 播放时（[held]）不刷新，放完以后只刷新一次。退出播放、收藏或标记了什么时，页面本来就会刷新一遍，攒着的不用再来一次。
 * - 这台电视自己的改动服务器也会发回来，不算。
 */
internal data class RefreshPlan(
    val pending: Pending? = null,
    val held: Boolean = false,
    private val notBefore: Long = 0,
    private val refreshedAt: Long? = null,
    private val ownChangeAt: Long? = null,
) {
    /** [firstAt] 是最早一条的时间，[gapMs] 是离上一次刷新至少隔多久。 */
    data class Pending(val firstAt: Long, val quietAt: Long, val gapMs: Long)

    /** 该刷新的时间；没有要刷新的，或者现在不能刷新时为 null。 */
    val dueAt: Long?
        get() = pending?.takeUnless { held }?.let {
            maxOf(
                minOf(it.quietAt, it.firstAt + ServerChanges.MAX_WAIT_MS),
                notBefore,
                (refreshedAt ?: -it.gapMs) + it.gapMs,
            )
        }

    fun add(now: Long, quietMs: Long, gapMs: Long) = copy(
        pending = Pending(
            firstAt = pending?.firstAt ?: now,
            quietAt = now + quietMs,
            gapMs = minOf(pending?.gapMs ?: gapMs, gapMs),
        ),
    )

    /**
     * 正在存自己的改动时收到的先攒着，存下后由 [onOwnChange] 去掉。标记一整部剧时服务器只列出里面的集和季，
     * 认不出是不是自己改的，所以只看时间；正好这几秒里在别处也改了什么，会等到下一次刷新才看到。
     */
    fun onUserDataChanged(now: Long) = if (ownChangeAt != null && now - ownChangeAt < ServerChanges.ECHO_MS) {
        this
    } else {
        add(now, ServerChanges.QUIET_MS, ServerChanges.USER_DATA_GAP_MS)
    }

    /** 自己改了什么，页面正在刷新。 */
    fun onOwnChange(now: Long) = copy(pending = null, ownChangeAt = now)

    fun hold(held: Boolean, now: Long) =
        copy(held = held, notBefore = if (this.held && !held) now + ServerChanges.SETTLE_MS else notBefore)

    fun onRefreshed(now: Long) = copy(pending = null, refreshedAt = now)
}
