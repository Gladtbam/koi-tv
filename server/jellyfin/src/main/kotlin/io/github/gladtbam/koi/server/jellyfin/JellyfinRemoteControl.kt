package io.github.gladtbam.koi.server.jellyfin

import android.util.Log
import io.github.gladtbam.koi.core.model.PlayMode
import io.github.gladtbam.koi.core.model.PlaystateAction
import io.github.gladtbam.koi.core.model.RemoteCommand
import io.github.gladtbam.koi.core.model.RemoteControlService
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.server.common.TICKS_PER_MILLISECOND
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import org.jellyfin.sdk.api.client.extensions.sessionApi
import org.jellyfin.sdk.model.api.GeneralCommand
import org.jellyfin.sdk.model.api.GeneralCommandMessage
import org.jellyfin.sdk.model.api.GeneralCommandType
import org.jellyfin.sdk.model.api.MediaType
import org.jellyfin.sdk.model.api.PlayCommand
import org.jellyfin.sdk.model.api.PlayMessage
import org.jellyfin.sdk.model.api.PlayRequest
import org.jellyfin.sdk.model.api.PlaystateCommand
import org.jellyfin.sdk.model.api.PlaystateMessage
import org.jellyfin.sdk.model.api.PlaystateRequest

private const val TAG = "JellyfinRemote"

/** 手机上能用的通用指令。音量由电视自己管，不声明。 */
internal val SUPPORTED_COMMANDS = listOf(
    GeneralCommandType.DISPLAY_MESSAGE,
    GeneralCommandType.SET_AUDIO_STREAM_INDEX,
    GeneralCommandType.SET_SUBTITLE_STREAM_INDEX,
)

/**
 * 接收手机发来的遥控指令。先声明能力（可以被遥控、能播视频），服务器才会在手机上列出 Koi；
 * 声明只记在服务器的内存里，服务器重启后就没了，所以每次重连上都再声明一次。
 * 指令从 [JellyfinSocket] 来：Koi 自己的 WebSocket 连接，有人收集时连接，断了自己重连。
 */
@Singleton
internal class JellyfinRemoteControl @Inject constructor(
    private val clients: JellyfinClients,
    private val socket: JellyfinSocket,
) : RemoteControlService {

    override fun commands(session: Session): Flow<RemoteCommand> = channelFlow {
        if (!declare(session)) return@channelFlow
        Log.i(TAG, "已声明可以被遥控，开始接收指令")
        var declaring: Job? = null
        socket.events(session).collect { event ->
            when (event) {
                JellyfinSocketEvent.Connected -> {
                    declaring?.cancel()
                    declaring = launch { declare(session) }
                }
                is JellyfinSocketEvent.Message -> when (val message = event.message) {
                    is PlayMessage -> message.data?.toRemoteCommand()
                    is PlaystateMessage -> message.data?.toRemoteCommand()
                    is GeneralCommandMessage -> message.data?.toRemoteCommand()
                    else -> null
                }?.let { send(it) }
            }
        }
    }

    /** 声明能力，连不上时等一会儿再试；令牌失效时返回 false。 */
    private suspend fun declare(session: Session): Boolean {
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
            if (declared is ServerResult.Success) return true
            if ((declared as ServerResult.Failure).error == ServerError.SESSION_EXPIRED) return false
            delay(retryDelay)
            retryDelay = (retryDelay * 2).coerceAtMost(RETRY_MAX_MS)
        }
    }

    private companion object {
        const val RETRY_MIN_MS = 5_000L
        const val RETRY_MAX_MS = 60_000L
    }
}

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

internal fun GeneralCommand.toRemoteCommand(): RemoteCommand? {
    val args = arguments.orEmpty()
    return when (name) {
        GeneralCommandType.SET_AUDIO_STREAM_INDEX -> args.intArgument("Index")?.let(RemoteCommand::SetAudioStream)
        GeneralCommandType.SET_SUBTITLE_STREAM_INDEX -> args.intArgument("Index")?.let(RemoteCommand::SetSubtitleStream)
        GeneralCommandType.DISPLAY_MESSAGE -> {
            val text = args.argument("Text") ?: return null
            RemoteCommand.DisplayMessage(args.argument("Header"), text, args.argument("TimeoutMs")?.toLongOrNull())
        }
        else -> null
    }
}

/** 参数名的大小写各客户端不一致（网页端发 `Index`，有的发 `index`）。 */
private fun Map<String, String?>.argument(name: String): String? =
    entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value?.takeIf { it.isNotBlank() }

private fun Map<String, String?>.intArgument(name: String): Int? = argument(name)?.trim()?.toIntOrNull()
