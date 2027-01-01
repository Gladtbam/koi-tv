package io.github.gladtbam.koi.server.common

/**
 * 和服务器的长连接断了以后隔多久再连：先隔 [minMillis]，一直连不上时越隔越久。
 * 服务器说过自己要重启或关闭（[onGoingDown]）时，之后几分钟里一直隔 [minMillis]，它一恢复就能连上；
 * 好好连着突然断开的，几分钟里最多隔 [DROPPED_MAX_MS]：多半是电视断了网，等网好了马上要连上，不然一起看就跟不上了。
 */
class ReconnectPace(
    private val minMillis: Long,
    private val nowMillis: () -> Long = { System.nanoTime() / NANOS_PER_MILLI },
) {
    private var next = minMillis
    private var connectingAt = nowMillis()
    private var droppedUntil = connectingAt

    /** 在收消息的线程上改。 */
    @Volatile
    private var quickUntil: Long? = null

    /** 开始连接。 */
    fun onConnecting() {
        connectingAt = nowMillis()
    }

    fun onGoingDown() {
        quickUntil = nowMillis() + QUICK_MS
    }

    /** 电视的网络刚恢复，马上就会再连。这次还没连上的话（域名可能还解析不了），几分钟里也很快再连。 */
    fun onNetworkBack() {
        next = minMillis
        droppedUntil = nowMillis() + QUICK_MS
    }

    /** 没连上或者断开了，隔这么多毫秒再连。 */
    fun nextDelay(): Long {
        val now = nowMillis()
        if (quickUntil?.let { now < it } == true) {
            next = minMillis
            return minMillis
        }
        // 连上过一阵才算好了：代理不放行 WebSocket 时每次都马上断开
        if (now - connectingAt >= STABLE_MS) {
            next = minMillis
            droppedUntil = now + QUICK_MS
        }
        return next.also { next = (next * 2).coerceAtMost(if (now < droppedUntil) DROPPED_MAX_MS else MAX_MS) }
    }

    private companion object {
        const val NANOS_PER_MILLI = 1_000_000L
        const val MAX_MS = 60_000L
        const val DROPPED_MAX_MS = 5_000L
        const val STABLE_MS = 60_000L
        const val QUICK_MS = 5 * 60_000L
    }
}
