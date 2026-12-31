package io.github.gladtbam.koi.server.emby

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
import io.github.gladtbam.koi.server.common.HTTP_UNAUTHORIZED
import io.github.gladtbam.koi.server.common.InterfaceCommands
import io.github.gladtbam.koi.server.common.ReconnectPace
import io.github.gladtbam.koi.server.common.TICKS_PER_MILLISECOND
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

private const val TAG = "EmbyRemote"

/** 手机上能用的通用指令。音量由电视自己管，不声明。 */
internal val EMBY_SUPPORTED_COMMANDS =
    listOf("DisplayMessage", "SetAudioStreamIndex", "SetSubtitleStreamIndex") + InterfaceCommands.NAMES

/** WebSocket 上收到的一条消息里 Koi 关心的部分。 */
internal sealed interface EmbySocketMessage {
    /** 遥控指令，或者内容变了的通知。 */
    data class Received(val message: ServerMessage) : EmbySocketMessage

    /** 服务器要求客户端每隔一段时间发一次 KeepAlive，否则会断开。 */
    data class ForceKeepAlive(val seconds: Long) : EmbySocketMessage
}

/**
 * Emby 的遥控和内容变了的通知：先声明能力（`POST /Sessions/Capabilities/Full`），再连 `/embywebsocket`（令牌要放在地址里）。
 * 服务器不让声明时照样连着收通知。服务器发来 ForceKeepAlive 后按它给的间隔的一半发 KeepAlive；连接断了等一会儿重连，一直连不上时越等越久。
 */
@Singleton
internal class EmbyRemoteControl @Inject constructor(private val http: EmbyHttp) : RemoteControlService {

    override fun messages(session: Session): Flow<ServerMessage> = channelFlow {
        val pace = ReconnectPace(RETRY_MIN_MS)
        while (isActive) {
            pace.onConnecting()
            val refused = declare(session)
            if (refused == ServerError.SESSION_EXPIRED) return@channelFlow
            // 根本没连上服务器，长连接也不用试
            if (refused != null && (refused.isUnreachable || refused == ServerError.SECURE_CONNECTION_FAILED)) {
                delay(pace.nextDelay())
                continue
            }
            val declaring = if (refused == null) null else launch { declareLater(session) }
            val closed = CompletableDeferred<Int?>()
            var keepAlive: Job? = null
            val socket = http.webSocket(
                session.server.baseUrl,
                "/embywebsocket",
                session.accessToken,
                // Emby 只按地址里的 api_key 和 deviceId 把这条连接算到 Koi 的会话上（网页端也是这样），
                // 只放请求头时能连上，但服务器不认为 Koi 可以被遥控
                mapOf("api_key" to session.accessToken, "deviceId" to http.info.deviceId),
                PING_INTERVAL_SECONDS,
                object : WebSocketListener() {
                    override fun onOpen(webSocket: WebSocket, response: Response) {
                        Log.i(TAG, "已连上服务器，开始接收消息")
                        trySend(ServerChange.Connected)
                    }

                    override fun onMessage(webSocket: WebSocket, text: String) {
                        when (val message = parseEmbySocketMessage(text, session.userId)) {
                            is EmbySocketMessage.Received -> {
                                if (message.message is ServerChange.GoingDown) pace.onGoingDown()
                                trySend(message.message)
                            }
                            is EmbySocketMessage.ForceKeepAlive -> {
                                keepAlive?.cancel()
                                val interval = (message.seconds * 1000 / 2).coerceAtLeast(KEEP_ALIVE_MIN_MS)
                                keepAlive = launch {
                                    while (isActive) {
                                        webSocket.send(KEEP_ALIVE)
                                        delay(interval)
                                    }
                                }
                            }
                            null -> Unit
                        }
                    }

                    // 服务器主动关闭时要回应一下，不然 OkHttp 不算关完，要等心跳超时才发现断了
                    override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                        webSocket.close(NORMAL_CLOSURE, null)
                    }

                    override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                        closed.complete(null)
                    }

                    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                        // 不打印异常本身：地址里有令牌
                        Log.w(TAG, "遥控连接断开：${t.javaClass.simpleName}，状态码 ${response?.code}")
                        closed.complete(response?.code)
                    }
                },
            )
            try {
                val status = closed.await()
                if (status == HTTP_UNAUTHORIZED && !http.refusedBeforeServer(session.server.baseUrl)) return@channelFlow
            } finally {
                declaring?.cancel()
                keepAlive?.cancel()
                socket.cancel()
            }
            delay(pace.nextDelay())
        }
    }

    override suspend fun playingElsewhere(session: Session): ServerResult<List<PlayingElsewhere>> = callEmby(TAG) {
        val body = http.get(session.server.baseUrl, ActiveSessions.PATH, session.accessToken)
        ServerResult.Success(ActiveSessions.playingElsewhere(body, session.userId, http.info.deviceId))
    }

    override suspend fun stopElsewhere(session: Session, playing: PlayingElsewhere): ServerResult<Unit> =
        callEmby(TAG) {
            http.post(
                session.server.baseUrl,
                ActiveSessions.stopPath(playing.sessionId),
                session.accessToken,
                body = null,
            )
            ServerResult.Success(Unit)
        }

    override suspend fun otherDevices(session: Session): ServerResult<List<OtherDevice>> = callEmby(TAG) {
        val body = http.get(session.server.baseUrl, ActiveSessions.PATH, session.accessToken)
        ServerResult.Success(ActiveSessions.otherDevices(body, session.userId, http.info.deviceId))
    }

    override suspend fun playOn(session: Session, device: OtherDevice, play: RemoteCommand.Play): ServerResult<Unit> =
        callEmby(TAG) {
            val query = mapOf(
                "PlayCommand" to "PlayNow",
                "ItemIds" to play.itemIds.joinToString(","),
                "StartIndex" to play.startIndex,
                "StartPositionTicks" to play.startPositionMillis?.times(TICKS_PER_MILLISECOND),
                "MediaSourceId" to play.mediaSourceId,
                "AudioStreamIndex" to play.audioStreamIndex,
                "SubtitleStreamIndex" to play.subtitleStreamIndex,
            )
            http.post(
                session.server.baseUrl,
                ActiveSessions.playPath(device.sessionId),
                session.accessToken,
                body = null,
                query = query,
            )
            ServerResult.Success(Unit)
        }

    /** 告诉服务器 Koi 能被遥控；没成时返回原因。 */
    private suspend fun declare(session: Session): ServerError? = (
        callEmby(TAG) {
            http.post(session.server.baseUrl, "/Sessions/Capabilities/Full", session.accessToken, capabilitiesJson())
            ServerResult.Success(Unit)
        } as? ServerResult.Failure
        )?.error

    /** 服务器这次没让声明（比如正在启动）：连着的时候隔一会儿再声明，手机上才能遥控。 */
    private suspend fun declareLater(session: Session) {
        var retryDelay = RETRY_MIN_MS
        do {
            delay(retryDelay)
            retryDelay = (retryDelay * 2).coerceAtMost(RETRY_MAX_MS)
        } while (declare(session) !in setOf(null, ServerError.SESSION_EXPIRED))
    }

    private fun capabilitiesJson(): String = buildJsonObject {
        putJsonArray("PlayableMediaTypes") { add(JsonPrimitive("Video")) }
        putJsonArray("SupportedCommands") { EMBY_SUPPORTED_COMMANDS.forEach { add(JsonPrimitive(it)) } }
        put("SupportsMediaControl", true)
        put("SupportsPersistentIdentifier", true)
    }.toString()

    private companion object {
        const val RETRY_MIN_MS = 5_000L
        const val RETRY_MAX_MS = 60_000L
        const val KEEP_ALIVE_MIN_MS = 5_000L
        const val PING_INTERVAL_SECONDS = 30L
        const val NORMAL_CLOSURE = 1000
        const val KEEP_ALIVE = """{"MessageType":"KeepAlive"}"""
    }
}

private val socketJson = Json { ignoreUnknownKeys = true }

/** 解析一条 WebSocket 消息；不认识或者 Koi 不处理的返回 null。[userId] 是登录着的用户。 */
internal fun parseEmbySocketMessage(text: String, userId: String): EmbySocketMessage? {
    val root = runCatching { socketJson.parseToJsonElement(text) }.getOrNull() as? JsonObject ?: return null
    val data = root["Data"]
    return when (root.string("MessageType")) {
        "ForceKeepAlive" -> (data as? JsonPrimitive)?.longOrNull?.let { EmbySocketMessage.ForceKeepAlive(it) }
        "Play" -> (data as? JsonObject)?.toPlayCommand()?.let(EmbySocketMessage::Received)
        "Playstate" -> (data as? JsonObject)?.toPlaystateCommand()?.let(EmbySocketMessage::Received)
        "GeneralCommand" -> (data as? JsonObject)?.toGeneralCommand(userId)?.let(EmbySocketMessage::Received)
        "UserDataChanged" -> EmbySocketMessage.Received(ServerChange.UserDataChanged)
        "LibraryChanged" -> (data as? JsonObject)?.toLibraryChanged()?.let(EmbySocketMessage::Received)
        "ServerRestarting" -> EmbySocketMessage.Received(ServerChange.GoingDown(ServerDown.RESTARTING))
        "ServerShuttingDown" -> EmbySocketMessage.Received(ServerChange.GoingDown(ServerDown.STOPPED))
        else -> null
    }
}

private fun JsonObject.toLibraryChanged() = ServerChange.LibraryChanged(
    added = (this["ItemsAdded"] as? JsonArray)?.isNotEmpty() == true,
    changedIds = (strings("ItemsUpdated") + strings("ItemsRemoved")).toSet(),
    libraryIds = strings("CollectionFolders").toSet(),
)

private fun JsonObject.toPlayCommand(): RemoteCommand? {
    val ids = strings("ItemIds")
    if (ids.isEmpty()) return null
    return RemoteCommand.Play(
        itemIds = ids,
        startIndex = (long("StartIndex")?.toInt() ?: 0).coerceIn(0, ids.lastIndex),
        startPositionMillis = long("StartPositionTicks")?.let { it / TICKS_PER_MILLISECOND },
        mediaSourceId = string("MediaSourceId"),
        audioStreamIndex = long("AudioStreamIndex")?.toInt(),
        subtitleStreamIndex = long("SubtitleStreamIndex")?.toInt(),
        mode = when (string("PlayCommand")) {
            "PlayNext" -> PlayMode.NEXT
            "PlayLast" -> PlayMode.LAST
            else -> PlayMode.NOW
        },
    )
}

private fun JsonObject.toPlaystateCommand(): RemoteCommand? {
    val action = when (string("Command")) {
        "Stop" -> PlaystateAction.STOP
        "Pause" -> PlaystateAction.PAUSE
        "Unpause" -> PlaystateAction.UNPAUSE
        "PlayPause" -> PlaystateAction.PLAY_PAUSE
        "NextTrack" -> PlaystateAction.NEXT_TRACK
        "PreviousTrack" -> PlaystateAction.PREVIOUS_TRACK
        "Seek" -> PlaystateAction.SEEK
        "SeekRelative" -> PlaystateAction.SEEK_RELATIVE
        "Rewind" -> PlaystateAction.REWIND
        "FastForward" -> PlaystateAction.FAST_FORWARD
        else -> return null
    }
    return RemoteCommand.Playstate(action, long("SeekPositionTicks")?.let { it / TICKS_PER_MILLISECOND })
}

private fun JsonObject.toGeneralCommand(userId: String): ServerMessage? {
    val args = this["Arguments"] as? JsonObject ?: JsonObject(emptyMap())
    fun arg(name: String) = args.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }
        ?.value?.let { (it as? JsonPrimitive)?.contentOrNull }?.takeIf { it.isNotBlank() }
    return when (val name = string("Name")) {
        "SetAudioStreamIndex" -> arg("Index")?.trim()?.toIntOrNull()?.let(RemoteCommand::SetAudioStream)
        "SetSubtitleStreamIndex" -> arg("Index")?.trim()?.toIntOrNull()?.let(RemoteCommand::SetSubtitleStream)
        "DisplayMessage" -> arg("Text")?.let {
            RemoteCommand.DisplayMessage(arg("Header"), it, arg("TimeoutMs")?.toLongOrNull())
        }
        // 发送的人由服务器填，手机改不了
        else -> InterfaceCommands.parse(
            name,
            isOwn = string("ControllingUserId").equals(userId, ignoreCase = true),
            ::arg,
        )
    }
}

private fun JsonObject.strings(name: String): List<String> =
    (this[name] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()

private fun JsonObject.string(name: String): String? = (this[name] as? JsonPrimitive)?.contentOrNull

/** 数字有时以字符串发来。 */
private fun JsonObject.long(name: String): Long? {
    val value: JsonElement = this[name] ?: return null
    val primitive = value as? JsonPrimitive ?: return null
    return primitive.longOrNull ?: primitive.contentOrNull?.trim()?.toLongOrNull()
}
