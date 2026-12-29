package io.github.gladtbam.koi.server.common

import io.github.gladtbam.koi.core.model.OtherDevice
import io.github.gladtbam.koi.core.model.PlayingElsewhere
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull

/**
 * `/Sessions`：现在连着服务器的设备和各自在播什么，两家一样。
 *
 * 只挑要用的几个字段读：里面有各种客户端报上来的能力，用 SDK 的类型解析时，碰上一个不认识的值整份都读不出来。
 */
object ActiveSessions {
    const val PATH = "/Sessions"

    /** 让一台设备停止播放。 */
    fun stopPath(sessionId: String): String = "/Sessions/${urlEncode(sessionId)}/Playing/Stop"

    /** 让一台设备播放。 */
    fun playPath(sessionId: String): String = "/Sessions/${urlEncode(sessionId)}/Playing"

    /**
     * 账号 [userId] 在别的设备上看的视频，刚有动静的在前。[deviceId] 是 Koi 自己。读不懂时是空的。
     * 管理员能看到所有人的，只留自己的。[itemId] 把里面的条目编号换成 Koi 用的写法，认不出时为 null。
     */
    fun playingElsewhere(
        body: String,
        userId: String,
        deviceId: String,
        itemId: (String) -> String? = { it },
    ): List<PlayingElsewhere> = others(body, userId, deviceId).mapNotNull { it.toPlayingElsewhere(itemId) }

    /** 账号 [userId] 开着的、能让它播放视频的其他设备，刚有动静的在前。读不懂时是空的。 */
    fun otherDevices(body: String, userId: String, deviceId: String): List<OtherDevice> =
        others(body, userId, deviceId).mapNotNull { it.toOtherDevice() }

    private fun others(body: String, userId: String, deviceId: String): List<JsonObject> {
        val sessions = try {
            Json.parseToJsonElement(body) as? JsonArray
        } catch (_: SerializationException) {
            null
        }
        return sessions.orEmpty().filterIsInstance<JsonObject>()
            .filter { sameId(it.string("UserId"), userId) && it.string("DeviceId") != deviceId }
            .sortedByDescending { it.string("LastActivityDate").orEmpty() }
    }

    private fun JsonObject.toOtherDevice(): OtherDevice? {
        val playsVideo =
            (this["PlayableMediaTypes"] as? JsonArray).orEmpty().any {
                (it as? JsonPrimitive)?.contentOrNull == "Video"
            }
        if (!playsVideo || !isTrue("SupportsRemoteControl")) return null
        val app = string("Client")
        val name = string("DeviceName") ?: app ?: return null
        return OtherDevice(
            sessionId = string("Id") ?: return null,
            name = name,
            app = app?.takeIf { it != name },
            isPlaying = this["NowPlayingItem"] is JsonObject,
        )
    }

    private fun JsonObject.toPlayingElsewhere(convertId: (String) -> String?): PlayingElsewhere? {
        val item = this["NowPlayingItem"] as? JsonObject ?: return null
        if (item.string("Type") !in VIDEO_TYPES) return null
        val state = this["PlayState"] as? JsonObject
        return PlayingElsewhere(
            sessionId = string("Id") ?: return null,
            deviceName = string("DeviceName") ?: string("Client") ?: return null,
            itemId = item.string("Id")?.let(convertId) ?: return null,
            positionMillis = (state?.get("PositionTicks") as? JsonPrimitive)?.longOrNull?.div(TICKS_PER_MILLISECOND)
                ?: 0,
            canStop = isTrue("SupportsRemoteControl"),
            isPaused = state?.isTrue("IsPaused") == true,
        )
    }

    private fun JsonObject.isTrue(name: String): Boolean = (this[name] as? JsonPrimitive)?.booleanOrNull == true

    private fun JsonObject.string(name: String): String? =
        (this[name] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

    /** Jellyfin 的编号有的地方带横线，有的不带。 */
    private fun sameId(a: String?, b: String): Boolean =
        a?.replace("-", "").equals(b.replace("-", ""), ignoreCase = true)

    /** 和能直接播放的卡片一样；音乐、照片和电视直播不算。 */
    private val VIDEO_TYPES = setOf("Movie", "Episode", "Video", "MusicVideo", "Trailer")
}
