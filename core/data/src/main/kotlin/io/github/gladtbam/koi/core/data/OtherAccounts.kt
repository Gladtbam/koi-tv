package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.Session
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** 当前账号以外、在别的服务器上登录的账号。搜索时一起搜。 */
interface OtherAccounts {

    /**
     * 可以一起搜的会话，每台服务器一个，选好了能连的地址才发出，都发完就结束。
     *
     * 和 [current] 同一台服务器的不算，内容基本一样；设了 PIN 的不算，片名不能让没输过 PIN 的人看到。
     */
    fun searchable(current: Session): Flow<Session>

    /** 改用会话 [key]。 */
    fun switchTo(key: String)
}

internal class DefaultOtherAccounts @Inject constructor(
    private val sessions: SessionRepository,
    private val gate: AccountGate,
    private val addresses: ServerAddresses,
    @param:ApplicationScope private val scope: CoroutineScope,
) : OtherAccounts {

    override fun searchable(current: Session): Flow<Session> = channelFlow {
        val locked = gate.settings.first().locked
        val others = sessions.sessions.first()
            .filter { it.server.identity != current.server.identity && it.key !in locked }
            .distinctBy { it.server.identity }
        for (other in others) {
            launch {
                // 有几个地址时先选一个。电视换了网络时，地址上可能是别的设备，确认过才把令牌发过去
                addresses.prepare(other.key)
                val ready = sessions.sessions.first().firstOrNull { it.key == other.key } ?: return@launch
                if (addresses.confirm(ready.server)) send(ready)
            }
        }
    }

    // 换账号后搜索页马上就没了，放在应用级作用域里做
    override fun switchTo(key: String) {
        scope.launch { gate.enter(key) }
    }

    private val ServerInfo.identity get() = type to id
}
