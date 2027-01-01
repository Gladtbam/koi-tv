package io.github.gladtbam.koi.server.emby

import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.server.common.InterfaceCommands
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

private const val TAG = "EmbyRemote"

/** 手机上能用的通用指令。音量由电视自己管，不声明。 */
internal val EMBY_SUPPORTED_COMMANDS =
    listOf("DisplayMessage", "SetAudioStreamIndex", "SetSubtitleStreamIndex") + InterfaceCommands.NAMES

/** 告诉 Emby 服务器 Koi 能被手机遥控（`POST /Sessions/Capabilities/Full`）。 */
internal class EmbyCapabilities(private val http: EmbyHttp) {

    /** 告诉服务器 Koi 能被遥控；没成时返回原因。 */
    suspend fun declare(session: Session): ServerError? = (
        callEmby(TAG) {
            http.post(session.server.baseUrl, "/Sessions/Capabilities/Full", session.accessToken, capabilitiesJson())
            ServerResult.Success(Unit)
        } as? ServerResult.Failure
        )?.error

    /** 服务器这次没让声明（比如正在启动）：连着的时候隔一会儿再声明，手机上才能遥控。 */
    suspend fun declareLater(session: Session) {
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
    }
}
