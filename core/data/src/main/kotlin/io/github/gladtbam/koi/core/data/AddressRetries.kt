package io.github.gladtbam.koi.core.data

import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.update

/** 哪些服务器的地址过一会儿要再选一次：几个都用不了的，和中途换到了后面的地址上的。键都是服务器 ID。 */
internal class AddressRetries {
    private val _unusable = MutableStateFlow(emptySet<String>())

    /** 几个地址都用不了的。 */
    val unusable: StateFlow<Set<String>> = _unusable

    /** 正在用的不是排在最前面的那个，比如局域网的断过。 */
    private val fallenBack = MutableStateFlow(emptySet<String>())

    fun failed(serverId: String) = _unusable.update { it + serverId }

    fun usable(serverId: String) = _unusable.update { it - serverId }

    /** 选好了一个，[preferred] 是不是排在最前面的。 */
    fun selected(serverId: String, preferred: Boolean) {
        usable(serverId)
        fallenBack.update { if (preferred) it - serverId else it + serverId }
    }

    /**
     * 选好以后等到该再选的时候。断了网，页面或者补报进度重新选的时候才会发现都用不了，这时要接着试；
     * 中途换到了后面的地址上，就隔一阵看一次前面的恢复没有。
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    suspend fun await(serverId: String) = combine(unusable, fallenBack) { unusable, fallenBack ->
        when (serverId) {
            in unusable -> INTERVAL
            in fallenBack -> GO_BACK_INTERVAL
            else -> null
        }
    }.distinctUntilChanged().filterNotNull().mapLatest { delay(it) }.first()

    companion object {
        val INTERVAL = 10.seconds
        private val GO_BACK_INTERVAL = 5.minutes
    }
}
