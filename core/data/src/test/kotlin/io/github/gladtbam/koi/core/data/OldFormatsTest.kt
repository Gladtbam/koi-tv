package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.data.sync.StoredSync
import io.github.gladtbam.koi.core.data.transfer.SettingsFile
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.SerialKind
import kotlinx.serialization.descriptors.elementDescriptors
import kotlinx.serialization.descriptors.elementNames
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 从旧版本更新上来，存着的账号、设置和记录一项也不能丢。
 *
 * src/test/resources/v0.22.0 里的文件由那个版本的代码生成：每个文件的每一项都写上了值，enums.json 是各个选项
 * 当时可以存的名字。哪一项改了名、删了或者换了类型，这里就会发现；确实要改时，先写好从旧格式转过来的代码。
 */
@OptIn(ExperimentalSerializationApi::class)
class OldFormatsTest {

    /** 默认值也写出来，才看得出是不是真的读到了。 */
    private val everything = Json(StoredJson) { encodeDefaults = true }

    @Test
    fun `旧版本存的每一项现在都读得出来`() {
        val lost = FILES.flatMap { (name, serializer) ->
            val old = Json.parseToJsonElement(resource("$name.json"))
            lost(name, old, reread(serializer, old))
        }
        assertEquals(emptyList<String>(), lost)
    }

    @Test
    fun `旧版本能选的每一个选项现在都认得`() {
        val now = mutableMapOf<String, Set<String>>()
        FILES.values.forEach { collectEnums(it.descriptor, now) }
        val old = Json.decodeFromString<Map<String, Set<String>>>(resource("enums.json"))
        val lost = old.mapValues { (type, names) -> names - now[type].orEmpty() }.filterValues { it.isNotEmpty() }
        assertEquals(emptyMap<String, Set<String>>(), lost)
    }

    private fun <T> reread(serializer: KSerializer<T>, old: JsonElement): JsonElement =
        everything.encodeToJsonElement(serializer, StoredJson.decodeFromJsonElement(serializer, old))

    private fun lost(path: String, old: JsonElement, now: JsonElement?): List<String> = when {
        old is JsonObject && now is JsonObject -> old.flatMap { (key, value) -> lost("$path.$key", value, now[key]) }
        old is JsonArray && now is JsonArray -> old.indices.flatMap { lost("$path[$it]", old[it], now.getOrNull(it)) }
        old == now -> emptyList()
        else -> listOf("$path：$old → $now")
    }

    private fun collectEnums(descriptor: SerialDescriptor, into: MutableMap<String, Set<String>>) {
        // 任意的 JSON，里面套着自己
        if (descriptor.serialName.startsWith("kotlinx.serialization.json.")) return
        if (descriptor.kind == SerialKind.ENUM) {
            into[descriptor.serialName.removeSuffix("?")] = descriptor.elementNames.toSet()
        } else {
            descriptor.elementDescriptors.forEach { collectEnums(it, into) }
        }
    }

    private fun resource(name: String): String =
        checkNotNull(javaClass.getResource("/v0.22.0/$name")) { "没有 $name" }.readText()

    private companion object {
        val FILES: Map<String, KSerializer<*>> = mapOf(
            "sessions" to StoredSessions.serializer(),
            "playback_settings" to PlaybackSettings.serializer(),
            "font_rules" to StoredFontRules.serializer(),
            "home_layout" to StoredHomeLayouts.serializer(),
            "library_views" to StoredLibraryViews.serializer(),
            "rewatches" to StoredRewatches.serializer(),
            "search_history" to StoredSearchHistory.serializer(),
            "stopped_reports" to StoredStops.serializer(),
            "settings_sync" to StoredSync.serializer(),
            "playback_memory" to PlaybackMemory.serializer(),
            "exported_settings" to SettingsFile.serializer(),
        )
    }
}
