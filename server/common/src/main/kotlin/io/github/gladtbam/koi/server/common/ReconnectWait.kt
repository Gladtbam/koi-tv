package io.github.gladtbam.koi.server.common

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 长连接断了以后等到什么时候再连：按 [pace] 等，这期间（包括刚才正在连的时候）电视的网络恢复了就马上再连。
 * 在 [scope] 里看着网络，不再连了要 [stop]。
 */
class ReconnectWait(private val pace: ReconnectPace, network: NetworkReturns, scope: CoroutineScope) {
    private val returned = MutableStateFlow(0)
    private val watching = scope.launch { network.returns().collect { returned.update { it + 1 } } }

    /** 这次开始连接之前，网络恢复过几次。 */
    private var seen = 0

    /** 开始连接。 */
    fun onConnecting() {
        seen = returned.value
        pace.onConnecting()
    }

    fun onGoingDown() = pace.onGoingDown()

    /** 没连上或者断开了：等到该再连的时候。 */
    suspend fun await() {
        val back = withTimeoutOrNull(pace.nextDelay()) { returned.first { it != seen } }
        if (back != null) pace.onNetworkBack()
    }

    fun stop() = watching.cancel()
}
