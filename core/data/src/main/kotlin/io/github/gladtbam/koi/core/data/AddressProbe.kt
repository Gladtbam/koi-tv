package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.AddressCheck
import io.github.gladtbam.koi.core.model.ServerAuthenticator
import io.github.gladtbam.koi.core.model.ServerInfo
import java.net.URI
import java.net.URISyntaxException
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** 看服务器的地址上是不是它在回应。 */
internal class AddressProbe(private val authenticator: ServerAuthenticator) {

    /** 没有回应，或者过了 [TIMEOUT] 还没有结果时返回 null。 */
    suspend fun check(server: ServerInfo, address: String): AddressCheck? =
        withTimeoutOrNull(TIMEOUT) { authenticator.checkAddress(server, address) }

    /**
     * [addresses] 同时检查，有结果就返回，还没结果的不在里面。排在前面的优先，但最多等它 [PREFER_EARLIER]：
     * 连不上的局域网地址要等到超时才知道。
     */
    suspend fun checkAll(server: ServerInfo, addresses: List<String>): Map<String, AddressCheck> = coroutineScope {
        val results = MutableStateFlow(emptyMap<String, AddressCheck>())
        val probes = addresses.map { address ->
            launch {
                val result =
                    check(server, address) ?: AddressCheck.NoAnswer
                results.update { it + (address to result) }
            }
        }
        withTimeoutOrNull(PREFER_EARLIER) {
            addresses.zip(probes).forEach { (address, probe) ->
                probe.join()
                if (results.value[address] is AddressCheck.Found) return@withTimeoutOrNull
            }
        }
        val decided =
            results.first { found -> found.size == addresses.size || found.values.any { it is AddressCheck.Found } }
        coroutineContext.cancelChildren()
        decided
    }

    private companion object {
        val TIMEOUT = 4.seconds
        val PREFER_EARLIER = 1.5.seconds
    }
}

/** 用户写的是带协议的完整地址时，去掉末尾的斜杠返回；省略了协议的不知道该用哪种，返回 null。 */
internal fun completeAddress(text: String): String? {
    val uri = try {
        URI(text.trim())
    } catch (_: URISyntaxException) {
        return null
    }
    val scheme = uri.scheme?.lowercase()
    if ((scheme != "http" && scheme != "https") || uri.host == null) return null
    return "$scheme://${uri.rawAuthority}${uri.rawPath.orEmpty().trimEnd('/')}"
}
