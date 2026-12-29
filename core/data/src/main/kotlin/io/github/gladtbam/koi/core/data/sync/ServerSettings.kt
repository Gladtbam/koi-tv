package io.github.gladtbam.koi.core.data.sync

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

/**
 * 服务器上存着的设置。每组设置一个键（`koi.playback` 等），值是 JSON 文字；另有一个 `koi.sync` 记着哪台电视写过几次。
 * 一个值多长没有拆开存：Jellyfin 的这一列和 Emby 的整份内容都没有长度限制，一组也就几 KB。
 *
 * [content] 里只有读得懂的组。坏了的当作没有，留在服务器上，等这一组真的有改动时才覆盖。
 */
internal class ServerSettings(values: Map<String, String>) {

    val content: JsonObject = JsonObject(
        SyncedSettingsCodec.SECTIONS.mapNotNull { section ->
            values[PREFIX + section]?.let(::parse)?.let { section to it }
        }.toMap(),
    )

    /** Koi 在服务器上什么都没存，不算读不懂的。 */
    val isEmpty: Boolean = values.keys.none { it.startsWith(PREFIX) }

    private val sync: JsonObject = values[SYNC]?.let(::parse) ?: JsonObject(emptyMap())
    private val writers = (sync[WRITERS] as? JsonObject).orEmpty()

    /** 电视 [tv] 写过几次还看得出来：别的电视的写入把它的盖掉时，次数也跟着退回去。 */
    fun writesOf(tv: String): Int = (writers[tv] as? JsonPrimitive)?.intOrNull ?: 0

    /** 要写回去的几个键：[sections] 是内容变了的组，[tv] 写到第 [writes] 次。 */
    fun changes(sections: Map<String, JsonObject>, tv: String, writes: Int): Map<String, String> {
        // 最近写过的排在后面，太多时去掉最久没写的
        val latest = (writers - tv + (tv to JsonPrimitive(writes))).entries.toList().takeLast(MAX_WRITERS)
        val updated = JsonObject(sync + (WRITERS to JsonObject(latest.associate { it.toPair() })))
        return sections.entries.associate { (section, value) -> PREFIX + section to value.toString() } +
            (SYNC to updated.toString())
    }

    private fun parse(text: String): JsonObject? = try {
        Json.parseToJsonElement(text) as? JsonObject
    } catch (_: SerializationException) {
        null
    }

    companion object {
        /** Koi 自己的键都以它开头，清除时按它找。 */
        const val PREFIX = "koi."
        private const val SYNC = PREFIX + "sync"
        private const val WRITERS = "writers"
        private const val MAX_WRITERS = 20
    }
}
