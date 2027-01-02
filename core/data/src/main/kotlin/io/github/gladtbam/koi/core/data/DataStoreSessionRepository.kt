package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.HeaderRules
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.Session
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** [file] 里保存的会话：登录、换账号、删账号。删掉一个账号时，只属于它和它的服务器的内容也在这里一起删掉。 */
internal class DataStoreSessionRepository(private val file: SessionFile) : SessionRepository {

    override val activeSession: Flow<Session?> = file.contents
        .map { stored -> stored.sessions.firstOrNull { it.key == stored.activeKey } }
        .distinctUntilChanged()

    override val sessions: Flow<List<Session>> = file.contents
        .map { it.sessions }
        .distinctUntilChanged()

    /** 登录要存得下才算成功，存不下时抛 [java.io.IOException]。 */
    override suspend fun setActive(session: Session) {
        file.updateOrThrow { stored ->
            val previous = stored.sessions.firstOrNull { it.key == session.key }
            val saved = session.copy(
                permissions = session.permissions ?: previous?.permissions,
                avatarPath = session.avatarPath ?: previous?.avatarPath,
                syncPlay = session.syncPlay ?: previous?.syncPlay,
                administrator = session.administrator || previous?.administrator == true,
                nickname = previous?.nickname ?: stored.expiredNames[session.key],
                server = session.server.withKnownSettings(stored.knownServers()),
            )
            val sessions = if (previous == null) {
                stored.sessions + saved
            } else {
                stored.sessions.map { if (it.key == saved.key) saved else it }
            }
            stored.copy(
                sessions = sessions,
                activeKey = session.key,
                pins = stored.pins - session.key,
                expiredNames = stored.expiredNames - session.key,
                expiredServers = emptyMap(),
                requestHeaders = settingsAfterLogin(session.server, stored).let { settings ->
                    stored.requestHeaders.forServers(sessions).withLogin(settings[session.server.id]?.proxy) + settings
                },
            ).withServer(saved.server.id) { server ->
                // 这次登录用了新的地址时，这台服务器上的其他账号也有
                if (saved.server.addresses.isEmpty()) server else server.copy(addresses = saved.server.addresses)
            }
        }
        file.routes.clear()
    }

    /**
     * 登录 [server] 后该存的请求头和代理：这次填了新的就换掉原来的，没填就沿用这台服务器的。都没有时，如果登录时用着
     * 这个地址上别的服务器的（重装后换了 ID，或者在同一个反向代理后面），也照着存，不然登录之后反而连不上。
     */
    private fun settingsAfterLogin(server: ServerInfo, stored: StoredSessions): Map<String, StoredHeaders> {
        val saved = stored.requestHeaders[server.id]
        val headers = file.routes.entered(server) ?: saved?.headers?.ifEmpty { null } ?: file.routes.sentTo(server)
        val allowed = headers.filter { HeaderRules.problem(it, server.type) == null }
        val proxy = file.routes.enteredProxy(server) ?: saved?.proxy ?: file.routes.usedBy(server)
        return if (allowed.isEmpty() && proxy == null) {
            emptyMap()
        } else {
            mapOf(server.id to StoredHeaders(allowed, proxy = proxy))
        }
    }

    override suspend fun update(key: String, transform: (Session) -> Session) {
        file.update { stored ->
            stored.copy(sessions = stored.sessions.map { if (it.key == key) transform(it) else it })
        }
    }

    override suspend fun move(key: String, offset: Int) {
        file.update { stored ->
            val from = stored.sessions.indexOfFirst { it.key == key }
            if (from < 0) return@update stored
            val to = (from + offset).coerceIn(stored.sessions.indices)
            stored.copy(sessions = stored.sessions.toMutableList().apply { add(to, removeAt(from)) })
        }
    }

    override suspend fun switchTo(key: String) {
        file.update { stored ->
            if (stored.sessions.none { it.key == key }) stored else stored.copy(activeKey = key)
        }
    }

    override suspend fun expire(session: Session) = file.update { it.expire(session) }

    override suspend fun remove(key: String, next: String?) = file.update { stored ->
        val remaining = stored.sessions.filterNot { it.key == key }
        stored.copy(
            sessions = remaining,
            activeKey = when {
                stored.activeKey != key -> stored.activeKey
                remaining.any { it.key == next } -> next
                else -> null
            },
            pins = stored.pins - key,
            // 自己退出了最后一个账号：电视可能要给别人用，不能把人锁在设置外面
            settingsPin = stored.settingsPin.takeIf { remaining.isNotEmpty() },
            expiredNames = stored.expiredNames - key,
            requestHeaders = stored.requestHeaders.forServers(remaining),
            expiredServers = stored.expiredServers.forServers(remaining),
            addressSpeeds = stored.addressSpeeds.forServers(remaining),
            lanDeclined = stored.lanDeclined.intersect(remaining.map { it.server.id }.toSet()),
            lanAsked = stored.lanAsked.forServers(remaining),
        )
    }
}
