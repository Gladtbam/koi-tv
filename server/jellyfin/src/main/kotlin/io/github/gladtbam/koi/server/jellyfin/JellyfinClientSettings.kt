package io.github.gladtbam.koi.server.jellyfin

import io.github.gladtbam.koi.core.model.ClientSettings
import io.github.gladtbam.koi.core.model.ClientSettingsService
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.server.common.DisplayPreferences
import javax.inject.Inject
import javax.inject.Singleton
import org.jellyfin.sdk.api.client.HttpMethod
import org.jellyfin.sdk.model.FileInfo

private const val TAG = "JellyfinSettings"

/**
 * 不用 SDK 的 `DisplayPreferencesDto`：它的 CustomPrefs 之外的字段会按 SDK 的理解重写一遍，以后服务器加的字段就丢了。
 */
@Singleton
internal class JellyfinClientSettings @Inject constructor(private val clients: JellyfinClients) :
    ClientSettingsService {

    override suspend fun read(session: Session): ServerResult<ClientSettings> = clients.call(session, TAG) { api ->
        val response =
            api.request(
                HttpMethod.GET,
                DisplayPreferences.PATH,
                queryParameters = DisplayPreferences.query(session.userId),
            )
        DisplayPreferences.parse(response.body.decodeToString())?.let { ServerResult.Success(it) }
            ?: ServerResult.Failure(ServerError.UNKNOWN)
    }

    override suspend fun save(
        session: Session,
        read: ClientSettings,
        changes: Map<String, String?>,
    ): ServerResult<Unit> {
        val body = DisplayPreferences.edit(read.raw, changes) ?: return ServerResult.Failure(ServerError.UNKNOWN)
        return clients.call(session, TAG) { api ->
            api.request(
                HttpMethod.POST,
                DisplayPreferences.PATH,
                queryParameters = DisplayPreferences.query(session.userId),
                // 直接给 SDK 文字的话，它会当作 text/plain 发，服务器不收
                requestBody = FileInfo(body.encodeToByteArray(), "application/json"),
            )
            ServerResult.Success(Unit)
        }
    }
}
