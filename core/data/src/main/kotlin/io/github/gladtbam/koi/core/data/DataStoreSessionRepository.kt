package io.github.gladtbam.koi.core.data

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStore
import androidx.datastore.core.Serializer
import io.github.gladtbam.koi.core.model.PlaybackPermissions
import io.github.gladtbam.koi.core.model.Session
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/**
 * 用 DataStore 把会话存成应用私有目录里的 JSON 文件。
 *
 * 令牌以明文保存，靠的是应用私有目录和关闭备份（见 app 的清单和数据提取规则）。
 */
internal class DataStoreSessionRepository(
    private val dataStore: DataStore<StoredSessions>,
) : SessionRepository {

    override val activeSession: Flow<Session?> = dataStore.data
        .map { stored -> stored.sessions.firstOrNull { it.key == stored.activeKey } }
        .distinctUntilChanged()

    override val sessions: Flow<List<Session>> = dataStore.data
        .map { it.sessions }
        .distinctUntilChanged()

    override suspend fun setActive(session: Session) {
        dataStore.updateData { stored ->
            val previous = stored.sessions.firstOrNull { it.key == session.key }
            val saved = if (session.permissions == null) session.copy(permissions = previous?.permissions) else session
            StoredSessions(
                sessions = stored.sessions.filterNot { it.key == session.key } + saved,
                activeKey = session.key,
            )
        }
    }

    override suspend fun setPermissions(key: String, permissions: PlaybackPermissions) {
        dataStore.updateData { stored ->
            if (stored.sessions.none { it.key == key && it.permissions != permissions }) {
                stored
            } else {
                stored.copy(sessions = stored.sessions.map { if (it.key == key) it.copy(permissions = permissions) else it })
            }
        }
    }

    override suspend fun switchTo(key: String) {
        dataStore.updateData { stored ->
            if (stored.sessions.none { it.key == key }) stored else stored.copy(activeKey = key)
        }
    }

    override suspend fun clearActive() {
        dataStore.updateData { stored ->
            StoredSessions(
                sessions = stored.sessions.filterNot { it.key == stored.activeKey },
                activeKey = null,
            )
        }
    }

    override suspend fun remove(key: String, next: String?) {
        dataStore.updateData { stored ->
            val remaining = stored.sessions.filterNot { it.key == key }
            val activeKey = when {
                stored.activeKey != key -> stored.activeKey
                remaining.any { it.key == next } -> next
                else -> null
            }
            StoredSessions(sessions = remaining, activeKey = activeKey)
        }
    }
}

@Serializable
internal data class StoredSessions(
    val sessions: List<Session> = emptyList(),
    val activeKey: String? = null,
)

internal object StoredSessionsSerializer : Serializer<StoredSessions> {

    private val json = Json { ignoreUnknownKeys = true }

    override val defaultValue: StoredSessions = StoredSessions()

    override suspend fun readFrom(input: InputStream): StoredSessions = try {
        json.decodeFromString(StoredSessions.serializer(), input.readBytes().decodeToString())
    } catch (e: SerializationException) {
        throw CorruptionException("无法解析保存的会话", e)
    } catch (e: IllegalArgumentException) {
        throw CorruptionException("无法解析保存的会话", e)
    }

    override suspend fun writeTo(t: StoredSessions, output: OutputStream) {
        output.write(json.encodeToString(StoredSessions.serializer(), t).encodeToByteArray())
    }
}
