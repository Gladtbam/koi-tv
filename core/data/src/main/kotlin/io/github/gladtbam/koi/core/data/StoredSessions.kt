package io.github.gladtbam.koi.core.data

import androidx.datastore.core.Serializer
import io.github.gladtbam.koi.core.model.HeaderRules
import io.github.gladtbam.koi.core.model.ServerHeader
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerProxy
import io.github.gladtbam.koi.core.model.ServerRoute
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.serverUrl
import java.security.MessageDigest
import java.security.SecureRandom
import kotlinx.serialization.Serializable

@Serializable
internal data class StoredSessions(
    val sessions: List<Session> = emptyList(),
    val activeKey: String? = null,
    /** 会话的 key 对应它的 PIN。 */
    val pins: Map<String, StoredPin> = emptyMap(),
    val askOnStart: Boolean = true,
    /** 设置锁的 PIN，见 [SettingsLock]。 */
    val settingsPin: StoredPin? = null,
    /**
     * 服务器 ID 对应用户给它填的请求头和代理。和令牌一样是秘密，所以不放进 [ServerInfo]：它会随页面的状态交给系统保存。
     */
    val requestHeaders: Map<String, StoredHeaders> = emptyMap(),
    /** 令牌失效、还没重新登录的账号，用户给它起的名字。 */
    val expiredNames: Map<String, String> = emptyMap(),
    /** 服务器 ID 对应它的几个地址测出来的网速。 */
    val addressSpeeds: Map<String, MeasuredAddresses> = emptyMap(),
)

/** [addresses] 只在这台服务器上已经没有账号时才有：令牌失效后还没重新登录，要靠它认出是哪台服务器。 */
@Serializable
internal data class StoredHeaders(
    val headers: List<ServerHeader> = emptyList(),
    val addresses: List<String> = emptyList(),
    val proxy: ServerProxy? = null,
)

/** 改服务器 [serverId] 的请求头或代理，都没有了就不留。 */
internal fun StoredSessions.withSettings(
    serverId: String,
    transform: (StoredHeaders) -> StoredHeaders,
): StoredSessions {
    val changed = transform(requestHeaders[serverId] ?: StoredHeaders())
    val others = requestHeaders - serverId
    return copy(
        requestHeaders = if (changed.headers.isEmpty() && changed.proxy == null) {
            others
        } else {
            others + (serverId to changed)
        },
    )
}

/**
 * 几台服务器用着同一个代理、同一个用户名时，密码也换成 [proxy] 的。SOCKS5 代理要求登录时，系统不说是连哪台服务器的，
 * 见 ProxyLogins：留着旧的可能会拿它去登录。
 */
internal fun Map<String, StoredHeaders>.withLogin(proxy: ServerProxy?): Map<String, StoredHeaders> {
    if (proxy == null) return this
    return mapValues { (_, settings) ->
        val same = settings.proxy?.takeIf {
            it.type == proxy.type && it.host.equals(proxy.host, ignoreCase = true) && it.port == proxy.port &&
                it.user == proxy.user
        }
        if (same == null) settings else settings.copy(proxy = same.copy(password = proxy.password))
    }
}

internal fun <T> Map<String, T>.forServers(sessions: List<Session>): Map<String, T> =
    filterKeys { serverId -> sessions.any { it.server.id == serverId } }

/** 会话 [key] 就要删掉时，把它的服务器的地址和请求头记在一起。 */
internal fun StoredSessions.headersWithAddresses(key: String): Map<String, StoredHeaders> {
    val server = sessions.firstOrNull { it.key == key }?.server ?: return requestHeaders
    val headers = requestHeaders[server.id] ?: return requestHeaders
    return requestHeaders + (server.id to headers.copy(addresses = server.knownAddresses()))
}

private fun ServerInfo.knownAddresses(): List<String> = (allAddresses + baseUrl).distinct()

/** 保存着的服务器的地址、请求头和代理。都没填的也要有，见 [ServerRoute]。 */
internal fun StoredSessions.serverRoutes(): List<ServerRouteTable.Known> {
    fun route(serverId: String, addresses: List<String>): ServerRouteTable.Known {
        // 存之前检查过，这里再查一次：不合法的值会让网络库抛异常，异常信息里带着原文
        val headers =
            requestHeaders[serverId]?.headers.orEmpty().filter { HeaderRules.problem(it, type = null) == null }
        return ServerRouteTable.Known(
            serverId,
            ServerRoute(addresses.mapNotNull { serverUrl(it) }, headers, requestHeaders[serverId]?.proxy),
        )
    }
    val servers = sessions.groupBy({ it.server.id }, { it.server.knownAddresses() })
    return servers.map { (id, addresses) -> route(id, addresses.flatten().distinct()) } +
        (requestHeaders - servers.keys).map { (id, headers) -> route(id, headers.addresses) }
}

internal fun StoredSessions.withServer(serverId: String, transform: (ServerInfo) -> ServerInfo): StoredSessions =
    copy(sessions = sessions.map { if (it.server.id == serverId) it.copy(server = transform(it.server)) else it })

/**
 * 登录时只知道用了哪个地址：这台服务器以前填过几个地址时沿用，这次的地址不在里面就加上。
 * 填过的 MAC 地址、打开过的多连接加载和自动用最快的地址也沿用。
 */
internal fun ServerInfo.withKnownSettings(sessions: List<Session>): ServerInfo {
    val known = sessions.map { it.server }.filter { it.id == id }
    val knownAddresses = known.firstOrNull { it.addresses.isNotEmpty() }?.addresses
    return copy(
        addresses = if (addresses.isEmpty() && knownAddresses != null) {
            (knownAddresses + baseUrl).distinct()
        } else {
            addresses
        },
        macAddress = macAddress ?: known.firstNotNullOfOrNull { it.macAddress },
        parallelLoading = parallelLoading || known.any { it.parallelLoading },
        fastestAddress = fastestAddress || known.any { it.fastestAddress },
    )
}

/**
 * 加盐后的 PIN。四位数字挡不住拿到这个文件的人，何况令牌也在里面；
 * 不存原文是因为很多人在别处也用同一个 PIN。
 */
@Serializable
internal data class StoredPin(val salt: String, val hash: String) {

    fun matches(pin: String): Boolean = hash(salt, pin) == hash

    companion object {
        fun of(pin: String): StoredPin {
            val salt = ByteArray(SALT_BYTES).also { SecureRandom().nextBytes(it) }.toHexString()
            return StoredPin(salt, hash(salt, pin))
        }

        private fun hash(salt: String, pin: String): String =
            MessageDigest.getInstance("SHA-256").digest("$salt:$pin".toByteArray()).toHexString()

        private const val SALT_BYTES = 16
    }
}

internal object StoredSessionsSerializer : Serializer<StoredSessions> by StoredJsonSerializer(
    StoredSessions.serializer(),
    StoredSessions(),
    "会话",
)
