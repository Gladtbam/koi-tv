package io.github.gladtbam.koi.server.jellyfin

import android.util.Log
import io.github.gladtbam.koi.core.model.OtherDevice
import io.github.gladtbam.koi.core.model.PlayMode
import io.github.gladtbam.koi.core.model.PlayingElsewhere
import io.github.gladtbam.koi.core.model.PlaystateAction
import io.github.gladtbam.koi.core.model.RemoteCommand
import io.github.gladtbam.koi.core.model.RemoteControlService
import io.github.gladtbam.koi.core.model.ServerChange
import io.github.gladtbam.koi.core.model.ServerDown
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerMessage
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.server.common.ActiveSessions
import io.github.gladtbam.koi.server.common.InterfaceCommands
import io.github.gladtbam.koi.server.common.TICKS_PER_MILLISECOND
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import org.jellyfin.sdk.api.client.HttpMethod
import org.jellyfin.sdk.api.client.extensions.sessionApi
import org.jellyfin.sdk.model.api.GeneralCommand
import org.jellyfin.sdk.model.api.GeneralCommandMessage
import org.jellyfin.sdk.model.api.GeneralCommandType
import org.jellyfin.sdk.model.api.LibraryChangedMessage
import org.jellyfin.sdk.model.api.LibraryUpdateInfo
import org.jellyfin.sdk.model.api.MediaType
import org.jellyfin.sdk.model.api.OutboundWebSocketMessage
import org.jellyfin.sdk.model.api.PlayCommand
import org.jellyfin.sdk.model.api.PlayMessage
import org.jellyfin.sdk.model.api.PlayRequest
import org.jellyfin.sdk.model.api.PlaystateCommand
import org.jellyfin.sdk.model.api.PlaystateMessage
import org.jellyfin.sdk.model.api.PlaystateRequest
import org.jellyfin.sdk.model.api.ServerRestartingMessage
import org.jellyfin.sdk.model.api.ServerShuttingDownMessage
import org.jellyfin.sdk.model.api.UserDataChangedMessage
import org.jellyfin.sdk.model.serializer.toUUIDOrNull

private const val TAG = "JellyfinRemote"

/** 手机上能用的通用指令。音量由电视自己管，不声明。 */
internal val SUPPORTED_COMMANDS = listOf(
    GeneralCommandType.DISPLAY_MESSAGE,
    GeneralCommandType.SET_AUDIO_STREAM_INDEX,
    GeneralCommandType.SET_SUBTITLE_STREAM_INDEX,
) + GeneralCommandType.entries.filter { it.serialName in InterfaceCommands.NAMES }

/**
 * 接收手机发来的遥控指令和内容变了的通知。声明了能力（可以被遥控、能播视频），服务器才会在手机上列出 Koi；
 * 声明只记在服务器的内存里，服务器重启后就没了，所以每次连上都声明一次。声明没成也照样收通知。
 * 消息从 [JellyfinSocket] 来：Koi 自己的 WebSocket 连接，有人收集时连接，断了自己重连。
 */
@Singleton
internal class JellyfinRemoteControl @Inject constructor(
    private val clients: JellyfinClients,
    private val socket: JellyfinSocket,
) : RemoteControlService {

    override fun messages(session: Session): Flow<ServerMessage> = channelFlow {
        var declaring: Job? = null
        socket.events(session).collect { event ->
            when (event) {
                JellyfinSocketEvent.Connected -> {
                    declaring?.cancel()
                    declaring = launch { declare(session) }
                    send(ServerChange.Connected)
                }
                is JellyfinSocketEvent.Message -> event.message.toServerMessage(session.userId)?.let { send(it) }
            }
        }
    }

    override suspend fun playingElsewhere(session: Session): ServerResult<List<PlayingElsewhere>> =
        clients.call(session, TAG) { api ->
            val body = api.request(HttpMethod.GET, ActiveSessions.PATH).body.decodeToString()
            val playing =
                ActiveSessions.playingElsewhere(body, session.userId, api.deviceInfo.id) {
                    it.toUUIDOrNull()?.toString()
                }
            ServerResult.Success(playing)
        }

    override suspend fun stopElsewhere(session: Session, playing: PlayingElsewhere): ServerResult<Unit> =
        clients.call(session, TAG) { api ->
            api.sessionApi.sendPlaystateCommand(playing.sessionId, PlaystateCommand.STOP)
            ServerResult.Success(Unit)
        }

    override suspend fun otherDevices(session: Session): ServerResult<List<OtherDevice>> =
        clients.call(session, TAG) { api ->
            val body = api.request(HttpMethod.GET, ActiveSessions.PATH).body.decodeToString()
            ServerResult.Success(ActiveSessions.otherDevices(body, session.userId, api.deviceInfo.id))
        }

    override suspend fun playOn(session: Session, device: OtherDevice, play: RemoteCommand.Play): ServerResult<Unit> =
        clients.call(session, TAG) { api ->
            api.sessionApi.play(
                sessionId = device.sessionId,
                playCommand = PlayCommand.PLAY_NOW,
                itemIds = play.itemIds.mapNotNull { it.toUUIDOrNull() },
                startPositionTicks = play.startPositionMillis?.times(TICKS_PER_MILLISECOND),
                mediaSourceId = play.mediaSourceId,
                audioStreamIndex = play.audioStreamIndex,
                subtitleStreamIndex = play.subtitleStreamIndex,
                startIndex = play.startIndex,
            )
            ServerResult.Success(Unit)
        }

    /** 声明能力，连不上时等一会儿再试；令牌失效时不再试。 */
    private suspend fun declare(session: Session) {
        var retryDelay = RETRY_MIN_MS
        while (true) {
            val declared = clients.call(session, TAG) { api ->
                api.sessionApi.postCapabilities(
                    playableMediaTypes = listOf(MediaType.VIDEO),
                    supportedCommands = SUPPORTED_COMMANDS,
                    supportsMediaControl = true,
                    supportsPersistentIdentifier = true,
                )
                ServerResult.Success(Unit)
            }
            if (declared is ServerResult.Success) Log.i(TAG, "已声明可以被遥控")
            if (declared !is ServerResult.Failure || declared.error == ServerError.SESSION_EXPIRED) return
            delay(retryDelay)
            retryDelay = (retryDelay * 2).coerceAtMost(RETRY_MAX_MS)
        }
    }

    private companion object {
        const val RETRY_MIN_MS = 5_000L
        const val RETRY_MAX_MS = 60_000L
    }
}

/** 一起看的消息等 Koi 不在这里处理的返回 null。[userId] 是登录着的用户。 */
internal fun OutboundWebSocketMessage.toServerMessage(userId: String): ServerMessage? = when (this) {
    is PlayMessage -> data?.toRemoteCommand()
    is PlaystateMessage -> data?.toRemoteCommand()
    is GeneralCommandMessage -> data?.toServerMessage(userId)
    is UserDataChangedMessage -> ServerChange.UserDataChanged
    is LibraryChangedMessage -> data?.toServerChange()
    is ServerRestartingMessage -> ServerChange.GoingDown(ServerDown.RESTARTING)
    is ServerShuttingDownMessage -> ServerChange.GoingDown(ServerDown.STOPPED)
    else -> null
}

/** 消息里的 ID 不带横线，换成和条目一样的写法。 */
private fun LibraryUpdateInfo.toServerChange() = ServerChange.LibraryChanged(
    added = itemsAdded.isNotEmpty(),
    changedIds = (itemsUpdated + itemsRemoved).toItemIds(),
    libraryIds = collectionFolders.toItemIds(),
)

private fun List<String>.toItemIds(): Set<String> = mapNotNullTo(HashSet()) { it.toUUIDOrNull()?.toString() }

internal fun PlayRequest.toRemoteCommand(): RemoteCommand? {
    val ids = itemIds?.map { it.toString() }.orEmpty()
    if (ids.isEmpty()) return null
    return RemoteCommand.Play(
        itemIds = ids,
        startIndex = (startIndex ?: 0).coerceIn(0, ids.lastIndex),
        startPositionMillis = startPositionTicks?.let { it / TICKS_PER_MILLISECOND },
        mediaSourceId = mediaSourceId,
        audioStreamIndex = audioStreamIndex,
        subtitleStreamIndex = subtitleStreamIndex,
        mode = when (playCommand) {
            PlayCommand.PLAY_NEXT -> PlayMode.NEXT
            PlayCommand.PLAY_LAST -> PlayMode.LAST
            else -> PlayMode.NOW
        },
    )
}

internal fun PlaystateRequest.toRemoteCommand(): RemoteCommand = RemoteCommand.Playstate(
    action = when (command) {
        PlaystateCommand.STOP -> PlaystateAction.STOP
        PlaystateCommand.PAUSE -> PlaystateAction.PAUSE
        PlaystateCommand.UNPAUSE -> PlaystateAction.UNPAUSE
        PlaystateCommand.NEXT_TRACK -> PlaystateAction.NEXT_TRACK
        PlaystateCommand.PREVIOUS_TRACK -> PlaystateAction.PREVIOUS_TRACK
        PlaystateCommand.SEEK -> PlaystateAction.SEEK
        PlaystateCommand.REWIND -> PlaystateAction.REWIND
        PlaystateCommand.FAST_FORWARD -> PlaystateAction.FAST_FORWARD
        PlaystateCommand.PLAY_PAUSE -> PlaystateAction.PLAY_PAUSE
    },
    seekPositionMillis = seekPositionTicks?.let { it / TICKS_PER_MILLISECOND },
)

internal fun GeneralCommand.toServerMessage(userId: String): ServerMessage? {
    val args = arguments.orEmpty()
    return when (name) {
        GeneralCommandType.SET_AUDIO_STREAM_INDEX -> args.intArgument("Index")?.let(RemoteCommand::SetAudioStream)
        GeneralCommandType.SET_SUBTITLE_STREAM_INDEX -> args.intArgument("Index")?.let(RemoteCommand::SetSubtitleStream)
        GeneralCommandType.DISPLAY_MESSAGE -> {
            val text = args.argument("Text") ?: return null
            RemoteCommand.DisplayMessage(args.argument("Header"), text, args.argument("TimeoutMs")?.toLongOrNull())
        }
        // 发送的人由服务器填，手机改不了
        else -> InterfaceCommands.parse(
            name.serialName,
            isOwn = controllingUserId == userId.toUUIDOrNull(),
            args::argument,
        )
    }
}

/** 参数名的大小写各客户端不一致（网页端发 `Index`，有的发 `index`）。 */
private fun Map<String, String?>.argument(name: String): String? =
    entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value?.takeIf { it.isNotBlank() }

private fun Map<String, String?>.intArgument(name: String): Int? = argument(name)?.trim()?.toIntOrNull()
