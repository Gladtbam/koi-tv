package io.github.gladtbam.koi.core.data

import androidx.datastore.core.DataStore
import androidx.datastore.core.Serializer
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.Session
import java.security.MessageDigest
import java.security.SecureRandom
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable

/**
 * 用 DataStore 把会话存成应用私有目录里的 JSON 文件。
 *
 * 令牌以明文保存，靠的是应用私有目录和关闭备份（见 app 的清单和数据提取规则）。
 * 账号的 PIN 也在这个文件里，删掉账号时跟着删掉。
 */
internal class DataStoreSessionRepository(
    store: DataStore<StoredSessions>,
) : SessionRepository,
    AccountStore,
    ServerAddressStore {

    private val dataStore = MemoryFallbackDataStore(store)

    override val activeSession: Flow<Session?> = dataStore.data
        .map { stored -> stored.sessions.firstOrNull { it.key == stored.activeKey } }
        .distinctUntilChanged()

    override val sessions: Flow<List<Session>> = dataStore.data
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
                server = session.server.withKnownSettings(stored.sessions),
            )
            stored.copy(
                sessions = stored.sessions.filterNot { it.key == session.key } + saved,
                activeKey = session.key,
                pins = stored.pins - session.key,
            ).withServer(saved.server.id) { server ->
                // 这次登录用了新的地址时，这台服务器上的其他账号也有
                if (saved.server.addresses.isEmpty()) server else server.copy(addresses = saved.server.addresses)
            }
        }
    }

    override suspend fun update(key: String, transform: (Session) -> Session) {
        // 没有变化时 DataStore 不会重写文件
        dataStore.updateData { stored ->
            stored.copy(sessions = stored.sessions.map { if (it.key == key) transform(it) else it })
        }
    }

    override suspend fun switchTo(key: String) {
        dataStore.updateData { stored ->
            if (stored.sessions.none { it.key == key }) stored else stored.copy(activeKey = key)
        }
    }

    override suspend fun expire(key: String) = remove(key, next = null)

    override suspend fun remove(key: String, next: String?) {
        dataStore.updateData { stored ->
            val remaining = stored.sessions.filterNot { it.key == key }
            val activeKey = when {
                stored.activeKey != key -> stored.activeKey
                remaining.any { it.key == next } -> next
                else -> null
            }
            stored.copy(sessions = remaining, activeKey = activeKey, pins = stored.pins - key)
        }
    }

    override val accounts: Flow<StoredAccounts> = dataStore.data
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

    override suspend fun setAskOnStart(enabled: Boolean) {
        dataStore.updateData { it.copy(askOnStart = enabled) }
    }
}

/**
 * 登录时只知道用了哪个地址：这台服务器以前填过几个地址时沿用，这次的地址不在里面就加上。
 * 填过的 MAC 地址也沿用。
 */
private fun ServerInfo.withKnownSettings(sessions: List<Session>): ServerInfo {
    val known = sessions.map { it.server }.filter { it.id == id }
    val knownAddresses = known.firstOrNull { it.addresses.isNotEmpty() }?.addresses
    return copy(
        addresses = if (addresses.isEmpty() && knownAddresses != null) (knownAddresses + baseUrl).distinct() else addresses,
        macAddress = macAddress ?: known.firstNotNullOfOrNull { it.macAddress },
    )
}

@Serializable
internal data class StoredSessions(
    val sessions: List<Session> = emptyList(),
    val activeKey: String? = null,
    /** 会话的 key 对应它的 PIN。 */
    val pins: Map<String, StoredPin> = emptyMap(),
    val askOnStart: Boolean = true,
)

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
