package io.github.gladtbam.koi.core.data.sync

import kotlinx.serialization.json.JsonObject

/**
 * 逐项合并两份设置（[SyncedSettingsCodec] 编成的 JSON）。
 *
 * 不看时间也不比版本号，只看这台电视上改了什么：和 `base`（上次和服务器一致时的内容）不同的就是改过的。
 *
 * [defaults] 是全部默认值，用来分清两种 JSON 对象：默认是空的，是映射表（按键、字体、自己加的行），少一个键就是删掉了；
 * 其余的是固定的几个字段，少一个字段只说明写的那个版本不认识它，不能当作删掉。
 */
internal class SettingsMerge(private val defaults: JsonObject) {

    /**
     * 在 [server] 上放上这台电视改过的（[local] 和 [base] 不同的）几项，其余都照服务器的，包括这个版本不认识的。
     * [base] 为 null 时 [local] 的每一项都算改过。
     */
    fun merge(server: JsonObject, base: JsonObject?, local: JsonObject): JsonObject = merge(server, base, local, defaults)

    private fun merge(server: JsonObject, base: JsonObject?, local: JsonObject, defaults: JsonObject): JsonObject {
        val merged = server.toMutableMap()
        for ((key, mine) in local) {
            val before = base?.get(key)
            if (base != null && mine == before) continue
            val default = defaults[key]
            merged[key] = if (mine is JsonObject && default is JsonObject) {
                merge(server[key] as? JsonObject ?: JsonObject(emptyMap()), before as? JsonObject, mine, default)
            } else {
                mine
            }
        }
        if (defaults.isEmpty()) merged.keys -= (base ?: server).keys - local.keys
        return JsonObject(merged)
    }

    /** 补上 [content] 里缺的字段，用 [from] 的。映射表整张都没有时才补，里面缺的键是删掉的。 */
    fun complete(content: JsonObject, from: JsonObject): JsonObject = complete(content, from, defaults)

    private fun complete(content: JsonObject, from: JsonObject, defaults: JsonObject): JsonObject {
        if (defaults.isEmpty()) return content
        val completed = content.toMutableMap()
        for ((key, value) in from) {
            val existing = content[key]
            val default = defaults[key] as? JsonObject
            when {
                existing == null -> completed[key] = value
                existing is JsonObject && value is JsonObject && default != null -> completed[key] = complete(existing, value, default)
            }
        }
        return JsonObject(completed)
    }
}
