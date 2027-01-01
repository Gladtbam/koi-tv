package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.ServerInfo
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** 哪些服务器的地址核对过、什么时候核对的，哪些刚发现一个都连不上。 */
internal class AddressChecks(private val elapsedMillis: () -> Long) {
    /** [previous] 是刚刚还在用的地址：会话改成新地址要写一次存储，这之前不能当作没核对过。 */
    private data class Checked(val address: String, val at: Long, val previous: String?)

    /** 键是服务器 ID。 */
    private val checked = MutableStateFlow(emptyMap<String, Checked>())

    /** 服务器 ID 对应上次一个都连不上的时间；之后有连得上的就去掉。 */
    private val failedAt = ConcurrentHashMap<String, Long>()

    val changes: Flow<Any> = checked

    /** 核对过现在用的地址上就是 [server]。 */
    fun has(server: ServerInfo): Boolean =
        checked.value[server.id]?.let { server.baseUrl == it.address || server.baseUrl == it.previous } == true

    fun found(serverId: String, address: String, previous: String? = null) {
        failedAt.remove(serverId)
        checked.update { it + (serverId to Checked(address, elapsedMillis(), previous)) }
    }

    fun failed(serverId: String) {
        failedAt[serverId] = elapsedMillis()
    }

    fun forget(serverId: String) = checked.update { it - serverId }

    fun forgetAll() {
        checked.value = emptyMap()
    }

    /**
     * 上次选的还算数，不用再选：true 是选好了，false 是刚发现都连不上，null 是要选。
     * [lostAt] 是请求连不上的时间，在那以后选过的才算。
     */
    fun recent(serverId: String, lostAt: Long?): Boolean? {
        // 启动时后台和首页会一前一后来选，前一次刚等到超时，后一次不用再等一遍
        failedAt[serverId]?.let { return if (elapsedMillis() - it < FAILED_RECENTLY_MILLIS) false else null }
        val at = checked.value[serverId]?.at ?: return null
        val stillGood = if (lostAt == null) elapsedMillis() - at < RECENT_MILLIS else at >= lostAt
        return if (stillGood) true else null
    }

    private companion object {
        /** 这么久以内选过就不再选。 */
        const val RECENT_MILLIS = 10_000L

        /** 这么久以内刚发现都用不了，就不再等一遍；要比重试的间隔短。 */
        const val FAILED_RECENTLY_MILLIS = 3_000L
    }
}
