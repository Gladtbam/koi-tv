package io.github.gladtbam.koi.core.data.remote

import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.model.ServerChange
import io.github.gladtbam.koi.core.model.ServerDown
import io.github.gladtbam.koi.core.model.Session
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 当前账号 [session] 的服务器是不是自己说过要重启或关闭。这时连不上不是网络的问题，提示里写明；重新连上后停在错误提示上的页面自动重试。
 */
@Singleton
class ServerDowntime internal constructor(
    private val session: Flow<Session?>,
    private val changes: Flow<ServerChange>,
) {
    @Inject
    constructor(sessions: SessionRepository, remoteControl: RemoteControl) :
        // 不用 ReadySession：服务器正在重启、几个地址都连不上时，它也当作没有会话
        this(sessions.activeSession, remoteControl.serverChanges)

    private val _down = MutableStateFlow<ServerDown?>(null)

    /** 没说过、已经恢复了，或者过了 [EXPIRE_MS] 还没恢复（可能是别的问题了）时为 null。 */
    val down: StateFlow<ServerDown?> = _down.asStateFlow()

    private val _connections = MutableStateFlow(0)

    /** 每连上一次服务器（包括断线后重连）加一。 */
    val connections: StateFlow<Int> = _connections.asStateFlow()

    /** 应用启动时调用。 */
    fun start(scope: CoroutineScope) {
        scope.launch {
            session.map { it?.key }.distinctUntilChanged().collectLatest { account ->
                _down.value = null
                if (account != null) watch()
            }
        }
    }

    private suspend fun watch() {
        changes.filter { it is ServerChange.GoingDown || it == ServerChange.Connected }.collectLatest { change ->
            if (change is ServerChange.GoingDown) {
                _down.value = change.down
                delay(EXPIRE_MS)
                _down.value = null
            } else {
                _connections.update { it + 1 }
                // 页面重试还没读完，刚起来的服务器有时也还答不上来：这时不要换成别的说法闪一下
                if (_down.value != null) delay(SETTLE_MS)
                _down.value = null
            }
        }
    }

    internal companion object {
        const val EXPIRE_MS = 5 * 60_000L
        const val SETTLE_MS = 5_000L
    }
}
