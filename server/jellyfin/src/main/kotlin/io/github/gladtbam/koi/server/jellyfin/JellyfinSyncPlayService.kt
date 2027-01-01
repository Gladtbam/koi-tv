package io.github.gladtbam.koi.server.jellyfin

import io.github.gladtbam.koi.core.model.ServerClockReading
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.SyncPlayAccess
import io.github.gladtbam.koi.core.model.SyncPlayCommand
import io.github.gladtbam.koi.core.model.SyncPlayCommandType
import io.github.gladtbam.koi.core.model.SyncPlayEvent
import io.github.gladtbam.koi.core.model.SyncPlayGroup
import io.github.gladtbam.koi.core.model.SyncPlayGroupState
import io.github.gladtbam.koi.core.model.SyncPlayQueue
import io.github.gladtbam.koi.core.model.SyncPlayQueueItem
import io.github.gladtbam.koi.core.model.SyncPlayQueueReason
import io.github.gladtbam.koi.core.model.SyncPlayService
import io.github.gladtbam.koi.server.common.TICKS_PER_MILLISECOND
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.mapNotNull
import org.jellyfin.sdk.api.client.extensions.libraryApi
import org.jellyfin.sdk.api.client.extensions.showApi
import org.jellyfin.sdk.api.client.extensions.syncPlayApi
import org.jellyfin.sdk.api.client.extensions.systemApi
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.BufferRequestDto
import org.jellyfin.sdk.model.api.GroupInfoDto
import org.jellyfin.sdk.model.api.GroupStateType
import org.jellyfin.sdk.model.api.GroupUpdate
import org.jellyfin.sdk.model.api.IgnoreWaitRequestDto
import org.jellyfin.sdk.model.api.JoinGroupRequestDto
import org.jellyfin.sdk.model.api.NewGroupRequestDto
import org.jellyfin.sdk.model.api.NextItemRequestDto
import org.jellyfin.sdk.model.api.OutboundWebSocketMessage
import org.jellyfin.sdk.model.api.PingRequestDto
import org.jellyfin.sdk.model.api.PlayQueueUpdate
import org.jellyfin.sdk.model.api.PlayQueueUpdateReason
import org.jellyfin.sdk.model.api.PlayRequestDto
import org.jellyfin.sdk.model.api.PreviousItemRequestDto
import org.jellyfin.sdk.model.api.ReadyRequestDto
import org.jellyfin.sdk.model.api.SeekRequestDto
import org.jellyfin.sdk.model.api.SendCommand
import org.jellyfin.sdk.model.api.SendCommandType
import org.jellyfin.sdk.model.api.SyncPlayCommandMessage
import org.jellyfin.sdk.model.api.SyncPlayGroupDoesNotExistUpdate
import org.jellyfin.sdk.model.api.SyncPlayGroupJoinedUpdate
import org.jellyfin.sdk.model.api.SyncPlayGroupLeftUpdate
import org.jellyfin.sdk.model.api.SyncPlayGroupUpdateMessage
import org.jellyfin.sdk.model.api.SyncPlayLibraryAccessDeniedUpdate
import org.jellyfin.sdk.model.api.SyncPlayNotInGroupUpdate
import org.jellyfin.sdk.model.api.SyncPlayPlayQueueUpdate
import org.jellyfin.sdk.model.api.SyncPlayStateUpdate
import org.jellyfin.sdk.model.api.SyncPlayUserAccessType
import org.jellyfin.sdk.model.api.SyncPlayUserJoinedUpdate
import org.jellyfin.sdk.model.api.SyncPlayUserLeftUpdate

private const val TAG = "JellyfinSyncPlay"

/** 从一集开始一起看时，播放列表里最多放这么多集（这一集和后面的）。 */
private const val EPISODE_QUEUE_LIMIT = 100

/**
 * Jellyfin 的一起看。请求走 SDK 的 SyncPlay 接口，服务器的消息从 [JellyfinSocket] 来（和手机遥控共用一个连接）。
 *
 * SDK 收发时间时按系统时区转换成不带时区的 LocalDateTime，这里换回 Instant；
 * 收到的时间带着时区，发出的时间也带着本地时区偏移，服务器那边不会算错。
 */
@Singleton
internal class JellyfinSyncPlayService @Inject constructor(
    private val clients: JellyfinClients,
    private val socket: JellyfinSocket,
) : SyncPlayService {

    override suspend fun groups(session: Session): ServerResult<List<SyncPlayGroup>> =
        clients.call(session, TAG) { api ->
            ServerResult.Success(api.syncPlayApi.syncPlayGetGroups().content.map { it.toGroup() })
        }

    override suspend fun createGroup(session: Session, name: String): ServerResult<Unit> =
        clients.call(session, TAG) { api ->
            api.syncPlayApi.syncPlayCreateGroup(NewGroupRequestDto(groupName = name))
            ServerResult.Success(Unit)
        }

    override suspend fun joinGroup(session: Session, groupId: String): ServerResult<Unit> = request(session) {
        syncPlayJoinGroup(JoinGroupRequestDto(groupId = UUID.fromString(groupId)))
    }

    override suspend fun leaveGroup(session: Session): ServerResult<Unit> = request(session) { syncPlayLeaveGroup() }

    override suspend fun play(session: Session, itemId: String, startPositionMillis: Long): ServerResult<Unit> =
        clients.call(session, TAG) { api ->
            val id = UUID.fromString(itemId)
            val item = api.libraryApi.getItem(itemId = id, userId = session.userUuid).content
            val seriesId = item.seriesId
            // 剧集的一集：这一集和后面的几集一起放进去，播完组里自动接下一集
            val queue = if (item.type == BaseItemKind.EPISODE && seriesId != null) {
                api.showApi.getEpisodes(
                    seriesId = seriesId,
                    userId = session.userUuid,
                    startItemId = id,
                    isMissing = false,
                    limit = EPISODE_QUEUE_LIMIT,
                    enableImages = false,
                    enableUserData = false,
                ).content.items.map { it.id }.ifEmpty { listOf(id) }
            } else {
                listOf(id)
            }
            api.syncPlayApi.syncPlaySetNewQueue(
                PlayRequestDto(
                    playingQueue = queue,
                    playingItemPosition = queue.indexOf(id).coerceAtLeast(0),
                    startPositionTicks = startPositionMillis * TICKS_PER_MILLISECOND,
                ),
            )
            ServerResult.Success(Unit)
        }

    override suspend fun pause(session: Session): ServerResult<Unit> = request(session) { syncPlayPause() }

    override suspend fun unpause(session: Session): ServerResult<Unit> = request(session) { syncPlayUnpause() }

    override suspend fun seek(session: Session, positionMillis: Long): ServerResult<Unit> = request(session) {
        syncPlaySeek(SeekRequestDto(positionTicks = positionMillis.coerceAtLeast(0) * TICKS_PER_MILLISECOND))
    }

    override suspend fun nextItem(session: Session, playlistItemId: String): ServerResult<Unit> = request(session) {
        syncPlayNextItem(NextItemRequestDto(playlistItemId = UUID.fromString(playlistItemId)))
    }

    override suspend fun previousItem(session: Session, playlistItemId: String): ServerResult<Unit> = request(session) {
        syncPlayPreviousItem(PreviousItemRequestDto(playlistItemId = UUID.fromString(playlistItemId)))
    }

    override suspend fun buffering(
        session: Session,
        at: Instant,
        positionMillis: Long,
        isPlaying: Boolean,
        playlistItemId: String,
    ): ServerResult<Unit> = request(session) {
        syncPlayBuffering(
            BufferRequestDto(
                `when` = at.toLocal(),
                positionTicks = positionMillis.coerceAtLeast(0) * TICKS_PER_MILLISECOND,
                isPlaying = isPlaying,
                playlistItemId = UUID.fromString(playlistItemId),
            ),
        )
    }

    override suspend fun ready(
        session: Session,
        at: Instant,
        positionMillis: Long,
        isPlaying: Boolean,
        playlistItemId: String,
    ): ServerResult<Unit> = request(session) {
        syncPlayReady(
            ReadyRequestDto(
                `when` = at.toLocal(),
                positionTicks = positionMillis.coerceAtLeast(0) * TICKS_PER_MILLISECOND,
                isPlaying = isPlaying,
                playlistItemId = UUID.fromString(playlistItemId),
            ),
        )
    }

    override suspend fun ping(session: Session, pingMillis: Long): ServerResult<Unit> = request(session) {
        syncPlayPing(PingRequestDto(ping = pingMillis.coerceAtLeast(0)))
    }

    override suspend fun setIgnoreWait(session: Session, ignore: Boolean): ServerResult<Unit> = request(session) {
        syncPlaySetIgnoreWait(IgnoreWaitRequestDto(ignoreWait = ignore))
    }

    override suspend fun serverClock(session: Session): ServerResult<ServerClockReading> =
        clients.call(session, TAG) { api ->
            val time = api.systemApi.getUtcTime().content
            ServerResult.Success(
                ServerClockReading(time.requestReceptionTime.toInstant(), time.responseTransmissionTime.toInstant()),
            )
        }

    override fun events(session: Session): Flow<SyncPlayEvent> {
        // 一个收集者按收到的顺序处理：“已加入”要在播放列表之前，状态要和指令保持先后
        return socket.events(session).mapNotNull { event ->
            when (event) {
                JellyfinSocketEvent.Connected -> SyncPlayEvent.Connected
                is JellyfinSocketEvent.Message -> event.message.toSyncPlayEvent()
            }
        }
    }

    private suspend fun request(
        session: Session,
        block: suspend org.jellyfin.sdk.api.operations.SyncPlayApi.() -> Unit,
    ): ServerResult<Unit> = clients.call(session, TAG) { api ->
        api.syncPlayApi.block()
        ServerResult.Success(Unit)
    }
}

/** 和一起看无关的消息返回 null。 */
private fun OutboundWebSocketMessage.toSyncPlayEvent(): SyncPlayEvent? = when (this) {
    is SyncPlayGroupUpdateMessage -> data.toEvent()
    is SyncPlayCommandMessage -> data?.toCommand()?.let(SyncPlayEvent::Command)
    else -> null
}

private val Session.userUuid: UUID get() = UUID.fromString(userId)

private fun LocalDateTime.toInstant(): Instant = atZone(ZoneId.systemDefault()).toInstant()

private fun Instant.toLocal(): LocalDateTime = LocalDateTime.ofInstant(this, ZoneId.systemDefault())

internal fun SyncPlayUserAccessType?.toAccess(): SyncPlayAccess = when (this) {
    SyncPlayUserAccessType.CREATE_AND_JOIN_GROUPS -> SyncPlayAccess.CREATE_AND_JOIN
    SyncPlayUserAccessType.JOIN_GROUPS -> SyncPlayAccess.JOIN
    SyncPlayUserAccessType.NONE, null -> SyncPlayAccess.NONE
}

internal fun GroupStateType.toState(): SyncPlayGroupState = when (this) {
    GroupStateType.IDLE -> SyncPlayGroupState.IDLE
    GroupStateType.WAITING -> SyncPlayGroupState.WAITING
    GroupStateType.PAUSED -> SyncPlayGroupState.PAUSED
    GroupStateType.PLAYING -> SyncPlayGroupState.PLAYING
}

internal fun GroupInfoDto.toGroup(): SyncPlayGroup = SyncPlayGroup(
    id = groupId.toString(),
    name = groupName,
    state = state.toState(),
    participants = participants,
)

internal fun GroupUpdate.toEvent(): SyncPlayEvent? = when (this) {
    is SyncPlayGroupJoinedUpdate -> SyncPlayEvent.Joined(data.toGroup(), data.lastUpdatedAt.toInstant())
    is SyncPlayGroupLeftUpdate -> SyncPlayEvent.Left
    is SyncPlayNotInGroupUpdate -> SyncPlayEvent.NotInGroup
    is SyncPlayGroupDoesNotExistUpdate -> SyncPlayEvent.GroupGone
    is SyncPlayLibraryAccessDeniedUpdate -> SyncPlayEvent.LibraryAccessDenied
    is SyncPlayUserJoinedUpdate -> SyncPlayEvent.UserJoined(data)
    is SyncPlayUserLeftUpdate -> SyncPlayEvent.UserLeft(data)
    is SyncPlayStateUpdate -> SyncPlayEvent.StateChanged(data.state.toState())
    is SyncPlayPlayQueueUpdate -> SyncPlayEvent.QueueChanged(data.toQueue())
}

internal fun PlayQueueUpdate.toQueue(): SyncPlayQueue = SyncPlayQueue(
    reason = when (reason) {
        PlayQueueUpdateReason.NEW_PLAYLIST -> SyncPlayQueueReason.NEW_PLAYLIST
        PlayQueueUpdateReason.SET_CURRENT_ITEM -> SyncPlayQueueReason.SET_CURRENT_ITEM
        PlayQueueUpdateReason.NEXT_ITEM -> SyncPlayQueueReason.NEXT_ITEM
        PlayQueueUpdateReason.PREVIOUS_ITEM -> SyncPlayQueueReason.PREVIOUS_ITEM
        PlayQueueUpdateReason.REMOVE_ITEMS -> SyncPlayQueueReason.REMOVE_ITEMS
        else -> SyncPlayQueueReason.OTHER
    },
    lastUpdate = lastUpdate.toInstant(),
    items = playlist.map { SyncPlayQueueItem(it.itemId.toString(), it.playlistItemId.toString()) },
    playingIndex = playingItemIndex,
    startPositionMillis = startPositionTicks / TICKS_PER_MILLISECOND,
)

internal fun SendCommand.toCommand(): SyncPlayCommand = SyncPlayCommand(
    type = when (command) {
        SendCommandType.UNPAUSE -> SyncPlayCommandType.UNPAUSE
        SendCommandType.PAUSE -> SyncPlayCommandType.PAUSE
        SendCommandType.SEEK -> SyncPlayCommandType.SEEK
        SendCommandType.STOP -> SyncPlayCommandType.STOP
    },
    at = `when`.toInstant(),
    emittedAt = emittedAt.toInstant(),
    positionMillis = (positionTicks ?: 0L) / TICKS_PER_MILLISECOND,
    playlistItemId = playlistItemId.toString(),
)
