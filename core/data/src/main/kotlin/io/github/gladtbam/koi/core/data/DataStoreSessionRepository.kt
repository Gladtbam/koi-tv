package io.github.gladtbam.koi.core.data

import androidx.datastore.core.DataStore
import androidx.datastore.core.Serializer
import io.github.gladtbam.koi.core.model.HeaderRules
import io.github.gladtbam.koi.core.model.ServerHeader
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerProxy
import io.github.gladtbam.koi.core.model.ServerRoute
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.serverUrl
import io.github.gladtbam.koi.core.model.with
import io.github.gladtbam.koi.core.model.without
import java.security.MessageDigest
import java.security.SecureRandom
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.serialization.Serializable

/**
 * 用 DataStore 把会话存成应用私有目录里的 JSON 文件。
 *
 * 令牌以明文保存，靠的是应用私有目录和关闭备份（见 app 的清单和数据提取规则）。
 * 账号的 PIN、服务器的自定义请求头和代理也在这个文件里，删掉账号时跟着删掉。
 *
 * 请求头和代理每次有变化都告诉 [routes]，发请求的地方从它那里取。
 */
internal class DataStoreSessionRepository(
    store: DataStore<StoredSessions>,
    private val routes: ServerRouteTable = ServerRouteTable(),
) : SessionRepository,
    AccountStore,
    ServerAddressStore,
    CustomHeaders,
    ServerProxies {

    private val dataStore = MemoryFallbackDataStore(store) { routes.store(it.serverRoutes()) }

    /** 拿到会话的人马上会用它发请求，所以先把请求头和代理准备好。 */
    private val contents: Flow<StoredSessions> = dataStore.data.onEach { routes.load(it.serverRoutes()) }

    override val activeSession: Flow<Session?> = contents
        .map { stored -> stored.sessions.firstOrNull { it.key == stored.activeKey } }
        .distinctUntilChanged()

    override val sessions: Flow<List<Session>> = contents
        .map { it.sessions }
        .distinctUntilChanged()

    /** 登录要存得下才算成功，存不下时抛 [java.io.IOException]。 */
    override suspend fun setActive(session: Session) {
        dataStore.updateOrThrow { stored ->
            val previous = stored.sessions.firstOrNull { it.key == session.key }
            val saved = session.copy(
                permissions = session.permissions ?: previous?.permissions,
                avatarPath = session.avatarPath ?: previous?.avatarPath,
                syncPlay = session.syncPlay ?: previous?.syncPlay,
                administrator = session.administrator || previous?.administrator == true,
                nickname = previous?.nickname ?: stored.expiredNames[session.key],
                server = session.server.withKnownSettings(stored.sessions),
            )
            val sessions = if (previous == null) stored.sessions + saved else stored.sessions.map { if (it.key == saved.key) saved else it }
            stored.copy(
                sessions = sessions,
                activeKey = session.key,
                pins = stored.pins - session.key,
                expiredNames = stored.expiredNames - session.key,
                requestHeaders = settingsAfterLogin(session.server, stored).let { settings ->
                    stored.requestHeaders.forServers(sessions).withLogin(settings[session.server.id]?.proxy) + settings
                },
            ).withServer(saved.server.id) { server ->
                // 这次登录用了新的地址时，这台服务器上的其他账号也有
                if (saved.server.addresses.isEmpty()) server else server.copy(addresses = saved.server.addresses)
            }
        }
        routes.clear()
    }

    /**
     * 登录 [server] 后该存的请求头和代理：这次填了新的就换掉原来的，没填就沿用这台服务器的。都没有时，如果登录时用着
     * 这个地址上别的服务器的（重装后换了 ID，或者在同一个反向代理后面），也照着存，不然登录之后反而连不上。
     */
    private fun settingsAfterLogin(server: ServerInfo, stored: StoredSessions): Map<String, StoredHeaders> {
        val saved = stored.requestHeaders[server.id]
        val headers = routes.entered(server) ?: saved?.headers?.ifEmpty { null } ?: routes.sentTo(server)
        val allowed = headers.filter { HeaderRules.problem(it, server.type) == null }
        val proxy = routes.enteredProxy(server) ?: saved?.proxy ?: routes.usedBy(server)
        return if (allowed.isEmpty() && proxy == null) emptyMap() else mapOf(server.id to StoredHeaders(allowed, proxy = proxy))
    }

    override suspend fun update(key: String, transform: (Session) -> Session) {
        // 没有变化时 DataStore 不会重写文件
        dataStore.updateData { stored ->
            stored.copy(sessions = stored.sessions.map { if (it.key == key) transform(it) else it })
        }
    }

    override suspend fun move(key: String, offset: Int) {
        dataStore.updateData { stored ->
            val from = stored.sessions.indexOfFirst { it.key == key }
            if (from < 0) return@updateData stored
            val to = (from + offset).coerceIn(stored.sessions.indices)
            stored.copy(sessions = stored.sessions.toMutableList().apply { add(to, removeAt(from)) })
        }
    }

    override suspend fun switchTo(key: String) {
        dataStore.updateData { stored ->
            if (stored.sessions.none { it.key == key }) stored else stored.copy(activeKey = key)
        }
    }

    /** 令牌失效后多半会马上重新登录：服务器的请求头很长，留着不用再填一遍；给账号起的名字也留着。 */
    override suspend fun expire(key: String) = remove(key, next = null, expired = true)

    override suspend fun remove(key: String, next: String?) = remove(key, next, expired = false)

    private suspend fun remove(key: String, next: String?, expired: Boolean) {
        dataStore.updateData { stored ->
            val remaining = stored.sessions.filterNot { it.key == key }
            val name = stored.sessions.firstOrNull { it.key == key }?.nickname
            val activeKey = when {
                stored.activeKey != key -> stored.activeKey
                remaining.any { it.key == next } -> next
                else -> null
            }
            stored.copy(
                sessions = remaining,
                activeKey = activeKey,
                pins = stored.pins - key,
                expiredNames = when {
                    !expired -> stored.expiredNames - key
                    name == null -> stored.expiredNames
                    else -> stored.expiredNames + (key to name)
                },
                requestHeaders = if (expired) stored.headersWithAddresses(key) else stored.requestHeaders.forServers(remaining),
                addressSpeeds = stored.addressSpeeds.forServers(remaining),
            )
        }
    }

    override val accounts: Flow<StoredAccounts> = contents
        .map { stored ->
            val keys = stored.sessions.map { it.key }
            StoredAccounts(
                keys = keys,
                activeKey = stored.activeKey?.takeIf { it in keys },
                lock = AccountLockSettings(locked = stored.pins.keys, askOnStart = stored.askOnStart),
            )
        }
        .distinctUntilChanged()

    override suspend fun setPin(key: String, pin: String?) {
        dataStore.updateData { stored ->
            when {
                pin == null -> stored.copy(pins = stored.pins - key)
                stored.sessions.none { it.key == key } -> stored
                else -> stored.copy(pins = stored.pins + (key to StoredPin.of(pin)))
            }
        }
    }

    override suspend fun checkPin(key: String, pin: String): Boolean = dataStore.data.first().pins[key]?.matches(pin) == true

    override suspend fun updateAddresses(serverId: String, transform: (List<String>) -> List<String>) {
        dataStore.updateData { stored ->
            val known = stored.sessions.filter { it.server.id == serverId }.flatMap { it.server.allAddresses }.distinct()
            if (known.isEmpty()) return@updateData stored
            val addresses = transform(known).distinct()
            require(addresses.isNotEmpty())
            stored.withServer(serverId) { server ->
                server.copy(
                    baseUrl = server.baseUrl.takeIf { it in addresses } ?: addresses.first(),
                    addresses = addresses.takeIf { it.size > 1 }.orEmpty(),
                )
            }
        }
    }

    override suspend fun useAddress(serverId: String, stored: String, address: String) {
        dataStore.updateData { sessions ->
            sessions.withServer(serverId) { server ->
                if (stored !in server.allAddresses) return@withServer server
                val addresses = server.allAddresses.map { if (it == stored) address else it }.distinct()
                server.copy(baseUrl = address, addresses = addresses.takeIf { it.size > 1 }.orEmpty())
            }
        }
    }

    override suspend fun setMacAddress(serverId: String, macAddress: String?) {
        dataStore.updateData { stored -> stored.withServer(serverId) { it.copy(macAddress = macAddress) } }
    }

    override suspend fun setParallelLoading(serverId: String, enabled: Boolean) {
        dataStore.updateData { stored -> stored.withServer(serverId) { it.copy(parallelLoading = enabled) } }
    }

    override suspend fun setFastestAddress(serverId: String, enabled: Boolean) {
        dataStore.updateData { stored -> stored.withServer(serverId) { it.copy(fastestAddress = enabled) } }
    }

    override suspend fun addressSpeeds(serverId: String): MeasuredAddresses? = dataStore.data.first().addressSpeeds[serverId]

    override suspend fun saveAddressSpeeds(serverId: String, speeds: MeasuredAddresses) {
        dataStore.updateData { stored ->
            if (stored.sessions.none { it.server.id == serverId }) stored else stored.copy(addressSpeeds = stored.addressSpeeds + (serverId to speeds))
        }
    }

    override fun headerNames(serverId: String): Flow<List<String>> = contents
        .map { stored -> stored.requestHeaders[serverId]?.headers.orEmpty().map { it.name } }
        .distinctUntilChanged()

    override suspend fun putHeader(serverId: String, header: ServerHeader) = updateHeaders(serverId) { it.with(header) }

    override suspend fun removeHeader(serverId: String, name: String) = updateHeaders(serverId) { it.without(name) }

    private suspend fun updateHeaders(serverId: String, transform: (List<ServerHeader>) -> List<ServerHeader>) {
        dataStore.updateData { stored ->
            if (stored.sessions.none { it.server.id == serverId }) return@updateData stored
            stored.withSettings(serverId) { it.copy(headers = transform(it.headers)) }
        }
    }

    override fun proxy(serverId: String): Flow<ServerProxy?> = contents.map { it.requestHeaders[serverId]?.proxy }.distinctUntilChanged()

    override suspend fun setProxy(serverId: String, proxy: ServerProxy?) {
        dataStore.updateData { stored ->
            if (stored.sessions.none { it.server.id == serverId }) return@updateData stored
            stored.copy(requestHeaders = stored.requestHeaders.withLogin(proxy)).withSettings(serverId) { it.copy(proxy = proxy) }
        }
    }

    override suspend fun setAskOnStart(enabled: Boolean) {
        dataStore.updateData { it.copy(askOnStart = enabled) }
    }
}

/**
 * 登录时只知道用了哪个地址：这台服务器以前填过几个地址时沿用，这次的地址不在里面就加上。
 * 填过的 MAC 地址、打开过的多连接加载和自动用最快的地址也沿用。
 */
private fun ServerInfo.withKnownSettings(sessions: List<Session>): ServerInfo {
    val known = sessions.map { it.server }.filter { it.id == id }
    val knownAddresses = known.firstOrNull { it.addresses.isNotEmpty() }?.addresses
    return copy(
        addresses = if (addresses.isEmpty() && knownAddresses != null) (knownAddresses + baseUrl).distinct() else addresses,
        macAddress = macAddress ?: known.firstNotNullOfOrNull { it.macAddress },
        parallelLoading = parallelLoading || known.any { it.parallelLoading },
        fastestAddress = fastestAddress || known.any { it.fastestAddress },
    )
}

@Serializable
internal data class StoredSessions(
    val sessions: List<Session> = emptyList(),
    val activeKey: String? = null,
    /** 会话的 key 对应它的 PIN。 */
    val pins: Map<String, StoredPin> = emptyMap(),
    val askOnStart: Boolean = true,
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
private fun StoredSessions.withSettings(serverId: String, transform: (StoredHeaders) -> StoredHeaders): StoredSessions {
    val changed = transform(requestHeaders[serverId] ?: StoredHeaders())
    val others = requestHeaders - serverId
    return copy(requestHeaders = if (changed.headers.isEmpty() && changed.proxy == null) others else others + (serverId to changed))
}

/**
 * 几台服务器用着同一个代理、同一个用户名时，密码也换成 [proxy] 的。SOCKS5 代理要求登录时，系统不说是连哪台服务器的，
 * 见 ProxyLogins：留着旧的可能会拿它去登录。
 */
private fun Map<String, StoredHeaders>.withLogin(proxy: ServerProxy?): Map<String, StoredHeaders> {
    if (proxy == null) return this
    return mapValues { (_, settings) ->
        val same = settings.proxy?.takeIf {
            it.type == proxy.type && it.host.equals(proxy.host, ignoreCase = true) && it.port == proxy.port && it.user == proxy.user
        }
        if (same == null) settings else settings.copy(proxy = same.copy(password = proxy.password))
    }
}

private fun <T> Map<String, T>.forServers(sessions: List<Session>): Map<String, T> =
    filterKeys { serverId -> sessions.any { it.server.id == serverId } }

/** 会话 [key] 就要删掉时，把它的服务器的地址和请求头记在一起。 */
private fun StoredSessions.headersWithAddresses(key: String): Map<String, StoredHeaders> {
    val server = sessions.firstOrNull { it.key == key }?.server ?: return requestHeaders
    val headers = requestHeaders[server.id] ?: return requestHeaders
    return requestHeaders + (server.id to headers.copy(addresses = server.knownAddresses()))
}

private fun ServerInfo.knownAddresses(): List<String> = (allAddresses + baseUrl).distinct()

/** 保存着的服务器的地址、请求头和代理。都没填的也要有，见 [ServerRoute]。 */
private fun StoredSessions.serverRoutes(): List<ServerRouteTable.Known> {
    fun route(serverId: String, addresses: List<String>): ServerRouteTable.Known {
        // 存之前检查过，这里再查一次：不合法的值会让网络库抛异常，异常信息里带着原文
        val headers = requestHeaders[serverId]?.headers.orEmpty().filter { HeaderRules.problem(it, type = null) == null }
        return ServerRouteTable.Known(serverId, ServerRoute(addresses.mapNotNull { serverUrl(it) }, headers, requestHeaders[serverId]?.proxy))
    }
    val servers = sessions.groupBy({ it.server.id }, { it.server.knownAddresses() })
    return servers.map { (id, addresses) -> route(id, addresses.flatten().distinct()) } +
        (requestHeaders - servers.keys).map { (id, headers) -> route(id, headers.addresses) }
}

private fun StoredSessions.withServer(serverId: String, transform: (ServerInfo) -> ServerInfo): StoredSessions =
    copy(sessions = sessions.map { if (it.server.id == serverId) it.copy(server = transform(it.server)) else it })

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

internal object StoredSessionsSerializer : Serializer<StoredSessions> by StoredJsonSerializer(StoredSessions.serializer(), StoredSessions(), "会话")
