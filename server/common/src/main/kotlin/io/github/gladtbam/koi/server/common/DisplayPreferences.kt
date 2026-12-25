package io.github.gladtbam.koi.server.common

import io.github.gladtbam.koi.core.model.ClientSettings
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * `/DisplayPreferences/{id}` 的内容。Koi 只用 `CustomPrefs` 那张表里自己的键，其余字段（排序方式、服务器自己放进表里的几项）
 * 都按原文写回：写的时候服务器整份替换，少写的就没了。
 *
 * 读不懂时返回 null，不抛异常：解析的异常里带着原文，会跟着写进日志。
 */
object DisplayPreferences {

    /** 接口路径，id 和 client 都是 koi，和服务器自己的网页、别的客户端分开。 */
    const val PATH = "/DisplayPreferences/koi"

    private const val CUSTOM_PREFS = "CustomPrefs"

    fun query(userId: String): Map<String, String> = mapOf("userId" to userId, "client" to "koi")

    fun parse(body: String): ClientSettings? {
        val content = parseObject(body) ?: return null
        val values = customPrefs(content)?.mapNotNull { (key, value) ->
            (value as? JsonPrimitive)?.takeIf { it.isString }?.let { key to it.content }
        }
        return ClientSettings(values.orEmpty().toMap(), body)
    }

    /** 在 [raw] 上改 [changes]，值为 null 的去掉。[raw] 读不懂时返回 null。 */
    fun edit(raw: String, changes: Map<String, String?>): String? {
        val content = parseObject(raw) ?: return null
        val prefs = customPrefs(content).orEmpty().toMutableMap()
        for ((key, value) in changes) if (value == null) prefs -= key else prefs[key] = JsonPrimitive(value)
        return JsonObject(content + (CUSTOM_PREFS to JsonObject(prefs))).toString()
    }

    private fun parseObject(text: String): JsonObject? = try {
        Json.parseToJsonElement(text) as? JsonObject
    } catch (_: SerializationException) {
        null
    }

    private fun customPrefs(content: JsonObject): JsonObject? = when (val prefs = content[CUSTOM_PREFS]) {
        null, JsonNull -> null
        else -> prefs as? JsonObject
    }
}
