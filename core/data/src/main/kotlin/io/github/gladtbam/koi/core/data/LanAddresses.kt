package io.github.gladtbam.koi.core.data

import android.os.SystemClock
import io.github.gladtbam.koi.core.data.network.LocalNetworkAccess
import io.github.gladtbam.koi.core.data.network.LocalNetworkState
import io.github.gladtbam.koi.core.data.network.isLocalAddress
import io.github.gladtbam.koi.core.model.AddressCheck
import io.github.gladtbam.koi.core.model.ServerAuthenticator
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.hasLocalHost
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

/**
 * 只填了外网地址的服务器，可能和电视在同一个局域网里，看片却绕一圈外网。在局域网里找到它时问用户要不要添加那个地址。
 * 局域网里谁都能冒充它，所以用户看过地址、同意之前只核对服务器 ID，不发令牌，也不带用户填的请求头。
 */
interface LanAddresses {
    /** 找 [server] 的局域网地址，要几秒。已经有了、没找到、刚找过、不该问时为 null。 */
    suspend fun find(server: ServerInfo): String?

    /** 问题显示出来了：一天以内不再问。还没显示就关掉 Koi 的不算问过。 */
    suspend fun asked(server: ServerInfo)

    /** 用户同意：添加 [address]，排在最前面。又连不上了时什么也不改，返回 false。 */
    suspend fun accept(server: ServerInfo, address: String): Boolean

    /** 以后都不再问。 */
    suspend fun decline(server: ServerInfo)
}

@Singleton
internal class DefaultLanAddresses(
    private val addresses: ServerAddresses,
    private val store: ServerAddressStore,
    private val authenticator: ServerAuthenticator,
    private val localNetwork: LocalNetworkAccess,
    /** 给设置上了锁：用电视的人不该改设置。 */
    private val settingsLocked: Flow<Boolean>,
    private val isLocal: suspend (String) -> Boolean,
    private val elapsedMillis: () -> Long,
    private val nowMillis: () -> Long,
) : LanAddresses {

    @Inject
    constructor(
        addresses: ServerAddresses,
        store: ServerAddressStore,
        authenticator: ServerAuthenticator,
        localNetwork: LocalNetworkAccess,
        settingsLock: SettingsLock,
    ) : this(
        addresses,
        store,
        authenticator,
        localNetwork,
        settingsLock.enabled,
        isLocal = { isLocalAddress(it) },
        SystemClock::elapsedRealtime,
        System::currentTimeMillis,
    )

    private val probe = AddressProbe(authenticator)

    /** 各台服务器到什么时候才再找；改过地址的重新算。 */
    private val searchAgainAt = mutableMapOf<List<String>, Long>()

    override suspend fun find(server: ServerInfo): String? {
        val addresses = server.allAddresses
        if (searchAgainAt[addresses]?.let { elapsedMillis() < it } == true) return null
        // 不为这件事去问要不要允许连接局域网
        if (localNetwork.state.value != LocalNetworkState.ALLOWED) return null
        if (store.isLanDeclined(server.id) || settingsLocked.first()) return null
        if (addresses.any { isLocal(it) }) return null
        if (askedLately(server)) return null
        searchAgainAt[addresses] = elapsedMillis() + SEARCH_AGAIN_MS
        return authenticator.discoverLocalServers()
            .catch { }
            // 服务器报的可能是管理员设的外网地址
            .filter { it.id == server.id && hasLocalHost(it.address) }
            .take(MAX_CANDIDATES)
            // 装在容器里的报的常常是容器内部的地址，连不上
            .mapNotNull { reachable(server, it.address) }
            .firstOrNull()
    }

    override suspend fun asked(server: ServerInfo) {
        // 盒子刚开机时钟可能不对，过一会儿才改过来：这次打开期间按经过的时间算
        searchAgainAt[server.allAddresses] = elapsedMillis() + ASK_AGAIN_MS
        // 也要存下来：内存小的盒子上 Koi 在后台很快就被关掉，不然每次打开都问
        store.rememberLanAsked(server.id, LanQuestionAsked(server.allAddresses, nowMillis()))
    }

    /** 一天之内问过。改过地址的重新问；盒子的时钟不准，问的时候比现在还晚就当作很久以前。 */
    private suspend fun askedLately(server: ServerInfo): Boolean {
        val asked = store.lanAsked(server.id) ?: return false
        return asked.addresses == server.allAddresses && nowMillis() - asked.atMillis in 0 until ASK_AGAIN_MS
    }

    override suspend fun accept(server: ServerInfo, address: String): Boolean {
        val found = reachable(server, address) ?: return false
        // 用户在这之前反悔就什么也不改，开始改了就改完
        withContext(NonCancellable) { addresses.update(server) { listOf(found) + (it - found) } }
        return true
    }

    override suspend fun decline(server: ServerInfo) = store.declineLan(server.id)

    /** [address] 上真的是 [server] 时，返回实际用来连接的地址。 */
    private suspend fun reachable(server: ServerInfo, address: String): String? =
        (probe.check(server, address) as? AddressCheck.Found)?.address

    private companion object {
        /** 没找到的，过这么久再回到 Koi 时重新找：电视可能换了网络。 */
        const val SEARCH_AGAIN_MS = 10 * 60_000L

        const val ASK_AGAIN_MS = 24 * 60 * 60_000L

        const val MAX_CANDIDATES = 8
    }
}

/** 什么时候问过要不要添加局域网地址，当时服务器填着哪些地址。 */
@Serializable
internal data class LanQuestionAsked(val addresses: List<String>, val atMillis: Long)
