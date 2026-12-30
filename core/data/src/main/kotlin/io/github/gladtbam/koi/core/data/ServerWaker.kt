package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.AddressCheck
import io.github.gladtbam.koi.core.model.ServerAuthenticator
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.WakeOnLan
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 服务器休眠时用网络唤醒叫醒它，等它能连上。只对填过 MAC 地址的服务器起作用，见 [ServerInfo.macAddress]。
 *
 * 只在用户打开 Koi、选了账号时等：屏保和后台补报进度不为自己的事叫醒服务器。
 * 从后台切回来时页面已经开着，只发一次唤醒，不等，见 [ServerAddresses.start]。
 */
@Singleton
class ServerWaker @Inject internal constructor(
    private val sessions: SessionRepository,
    private val store: ServerAddressStore,
    private val authenticator: ServerAuthenticator,
    private val wakeOnLan: WakeOnLan,
) {
    private val _waking = MutableStateFlow(false)

    /** 服务器没有回应，正在叫醒它。 */
    val waking: StateFlow<Boolean> = _waking.asStateFlow()

    /** 进入会话 [key] 之前等它的服务器醒来，最多等 [WAKE_TIMEOUT]；等过时返回 true，不管最后有没有连上。不想等时取消就行。 */
    suspend fun awaitServer(key: String): Boolean {
        val server = sessions.sessions.first().firstOrNull { it.key == key }?.server ?: return false
        val macAddress = server.macAddress ?: return false
        // 醒着的服务器不会理会，不用等到发现连不上才发
        wakeOnLan.send(macAddress)
        if (server.answers()) return false
        _waking.value = true
        try {
            withTimeoutOrNull(WAKE_TIMEOUT) {
                do {
                    // 广播可能丢，隔一会儿再发
                    wakeOnLan.send(macAddress)
                    delay(RETRY_INTERVAL)
                } while (!server.answers())
            }
        } finally {
            _waking.value = false
        }
        return true
    }

    /** [macAddress] 为 null 时不再唤醒。同一台服务器上的几个账号一起改。 */
    suspend fun setMacAddress(server: ServerInfo, macAddress: String?) = store.setMacAddress(server.id, macAddress)

    /** 有一个地址上是这台服务器就行，不等其他的。 */
    private suspend fun ServerInfo.answers(): Boolean = withTimeoutOrNull(PROBE_TIMEOUT) {
        allAddresses.map { address -> flow { emit(authenticator.checkAddress(this@answers, address)) } }
            .merge()
            // 换了域名的也醒着，接下来会问用户要不要改用新地址
            .firstOrNull { it is AddressCheck.Found || it is AddressCheck.Moved }
    } != null

    private companion object {
        /** 从休眠醒来一般只要几秒，从关机启动的 NAS 要一分钟左右。 */
        val WAKE_TIMEOUT = 90.seconds
        val RETRY_INTERVAL = 3.seconds
        val PROBE_TIMEOUT = 4.seconds
    }
}
