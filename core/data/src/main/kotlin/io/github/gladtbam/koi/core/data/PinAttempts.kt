package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.PinCheck
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 连着输错几次 PIN 后要等一会儿才能再试，免得有人一个个试出来：四位数字只有一万种。
 * 每多错一次，等的时间加倍。只记在内存里，输对了就清掉。
 */
internal class PinAttempts(private val elapsedMillis: () -> Long) {

    private class Misses(val count: Int, val blockedUntil: Long)

    private val misses = ConcurrentHashMap<String, Misses>()
    private val checking = Mutex()

    /** 核对 [key] 的 PIN：还要等时不核对，错了记一次。 */
    suspend fun check(key: String, matches: suspend () -> Boolean): PinCheck = checking.withLock {
        val wait = waitMillis(key)
        if (wait > 0) return PinCheck.Blocked(wait)
        if (matches()) {
            forget(key)
            return PinCheck.Right
        }
        missed(key)
        waitMillis(key).let { if (it > 0) PinCheck.Blocked(it) else PinCheck.Wrong }
    }

    /** 账号 [key] 还要等多久才能再试，现在就能试时为 0。 */
    fun waitMillis(key: String): Long = misses[key]?.let { (it.blockedUntil - elapsedMillis()).coerceAtLeast(0) } ?: 0

    fun missed(key: String) {
        val count = (misses[key]?.count ?: 0) + 1
        val doubled = (count - FREE_MISSES).coerceIn(0, MAX_DOUBLINGS)
        val wait = if (count < FREE_MISSES) 0 else FIRST_WAIT_MS shl doubled
        misses[key] = Misses(count, elapsedMillis() + wait)
    }

    fun forget(key: String) {
        misses -= key
    }

    companion object {
        /** 错到这一次开始等。 */
        const val FREE_MISSES = 5
        const val FIRST_WAIT_MS = 30_000L

        /** 最多等 16 分钟。 */
        const val MAX_DOUBLINGS = 5
    }
}
