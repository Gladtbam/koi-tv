package io.github.gladtbam.koi.server.emby

import io.github.gladtbam.koi.core.model.ClientSettings
import io.github.gladtbam.koi.core.model.ClientSettingsService
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.server.common.DisplayPreferences
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "EmbySettings"

@Singleton
internal class EmbyClientSettings @Inject constructor(private val http: EmbyHttp) : ClientSettingsService {

    override suspend fun read(session: Session): ServerResult<ClientSettings> = callEmby(TAG) {
        val body =
            http.get(
                session.server.baseUrl,
                DisplayPreferences.PATH,
                session.accessToken,
                DisplayPreferences.query(session.userId),
            )
        DisplayPreferences.parse(body)?.let { ServerResult.Success(it) } ?: ServerResult.Failure(ServerError.UNKNOWN)
    }

    override suspend fun save(
        session: Session,
        read: ClientSettings,
        changes: Map<String, String?>,
    ): ServerResult<Unit> {
        val body = DisplayPreferences.edit(read.raw, changes) ?: return ServerResult.Failure(ServerError.UNKNOWN)
        return callEmby(TAG) {
            http.post(
                session.server.baseUrl,
                DisplayPreferences.PATH,
                session.accessToken,
                body,
                DisplayPreferences.query(session.userId),
            )
            ServerResult.Success(Unit)
        }
    }
}
