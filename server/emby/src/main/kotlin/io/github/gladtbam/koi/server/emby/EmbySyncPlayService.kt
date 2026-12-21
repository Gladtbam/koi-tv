package io.github.gladtbam.koi.server.emby

import io.github.gladtbam.koi.core.model.ServerClockReading
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.SyncPlayAccess
import io.github.gladtbam.koi.core.model.SyncPlayEvent
import io.github.gladtbam.koi.core.model.SyncPlayGroup
import io.github.gladtbam.koi.core.model.SyncPlayService
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/** Emby 没有一起看：入口不显示，请求都返回不支持。 */
@Singleton
internal class EmbySyncPlayService @Inject constructor() : SyncPlayService {
    private val unsupported: ServerResult<Unit> = ServerResult.Failure(ServerError.NOT_SUPPORTED)

    override suspend fun access(session: Session): ServerResult<SyncPlayAccess> = ServerResult.Success(SyncPlayAccess.NONE)

    override suspend fun groups(session: Session): ServerResult<List<SyncPlayGroup>> = ServerResult.Failure(ServerError.NOT_SUPPORTED)

    override suspend fun createGroup(session: Session, name: String) = unsupported

    override suspend fun joinGroup(session: Session, groupId: String) = unsupported

    override suspend fun leaveGroup(session: Session) = unsupported

    override suspend fun play(session: Session, itemId: String, startPositionMillis: Long) = unsupported

    override suspend fun pause(session: Session) = unsupported

    override suspend fun unpause(session: Session) = unsupported

    override suspend fun seek(session: Session, positionMillis: Long) = unsupported

    override suspend fun nextItem(session: Session, playlistItemId: String) = unsupported

    override suspend fun previousItem(session: Session, playlistItemId: String) = unsupported

    override suspend fun buffering(session: Session, at: Instant, positionMillis: Long, isPlaying: Boolean, playlistItemId: String) =
        unsupported

    override suspend fun ready(session: Session, at: Instant, positionMillis: Long, isPlaying: Boolean, playlistItemId: String) =
        unsupported

    override suspend fun ping(session: Session, pingMillis: Long) = unsupported

    override suspend fun setIgnoreWait(session: Session, ignore: Boolean) = unsupported

    override suspend fun serverClock(session: Session): ServerResult<ServerClockReading> =
        ServerResult.Failure(ServerError.NOT_SUPPORTED)

    override fun events(session: Session): Flow<SyncPlayEvent> = emptyFlow()
}
