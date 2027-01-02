package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.data.subtitles.StoredSubtitles
import io.github.gladtbam.koi.core.data.sync.StoredSync
import io.github.gladtbam.koi.core.data.transfer.SettingsFile
import io.github.gladtbam.koi.core.model.RemoteAction
import java.io.File
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.SerialKind
import kotlinx.serialization.descriptors.StructureKind
import kotlinx.serialization.descriptors.elementDescriptors
import kotlinx.serialization.descriptors.elementNames
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.encodeToJsonElement
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 从旧的正式版更新上来，存着的账号、设置和记录一项也不能丢。
 *
 * src/test/resources 里每个正式版一个文件夹，由那个版本的代码写出：每个文件的每一项都写上了值，enums.json 是各个选项
 * 当时可以存的名字。哪一项改了名、删了或者换了类型，这里就会发现；确实要改时，先写好从旧格式转过来的代码。
 *
 * 发正式版时写出新的一份，再加进 [VERSIONS]：
 *
 *     KOI_FORMATS=v0.31.0 ./gradlew :core:data:testDebugUnitTest --tests '*OldFormatsTest' --rerun
 */
@OptIn(ExperimentalSerializationApi::class)
class OldFormatsTest {

    /** 默认值也写出来，才看得出是不是真的读到了。 */
    private val everything = Json(StoredJson) { encodeDefaults = true }

    @Test
    fun `旧版本存的每一项现在都读得出来`() {
        val lost = VERSIONS.flatMap { (version, files) ->
            files.flatMap { name ->
                val old = Json.parseToJsonElement(resource(version, name))
                lost("$version $name", old, reread(FILES.getValue(name), old))
            }
        }
        assertEquals(emptyList<String>(), lost)
    }

    @Test
    fun `旧版本能选的每一个选项现在都认得`() {
        val now = names()
        val lost = VERSIONS.keys.flatMap { version ->
            Json.decodeFromString<Map<String, Set<String>>>(resource(version, "enums"))
                .mapValues { (type, names) -> names - now[type].orEmpty() }
                .filterValues { it.isNotEmpty() }
                .map { (type, names) -> "$version $type：$names" }
        }
        assertEquals(emptyList<String>(), lost)
    }

    /** 不是检查：设了 KOI_FORMATS 才写文件，见类的说明。 */
    @Test
    fun `写出这个版本的格式`() {
        val version = System.getenv("KOI_FORMATS") ?: return
        val folder = File("src/test/resources/$version").apply { mkdirs() }
        val pretty = Json { prettyPrint = true }
        fun write(name: String, content: JsonElement) =
            File(folder, "$name.json").writeText(pretty.encodeToString(JsonElement.serializer(), content) + "\n")
        FILES.forEach { (name, serializer) -> write(name, sample(serializer.descriptor)) }
        write("enums", Json.encodeToJsonElement(names().toSortedMap().mapValues { it.value.toList() }))
    }

    /** 每一项都有值的一份数据。选项取最后一个，一般不是默认的。 */
    private fun sample(descriptor: SerialDescriptor): JsonElement = when (val kind = descriptor.kind) {
        SerialKind.ENUM -> JsonPrimitive(descriptor.elementNames.last())
        StructureKind.LIST -> JsonArray(listOf(sample(descriptor.getElementDescriptor(0))))
        StructureKind.MAP -> JsonObject(
            mapOf(
                (sample(descriptor.getElementDescriptor(0)) as JsonPrimitive).content to
                    sample(descriptor.getElementDescriptor(1)),
            ),
        )
        StructureKind.CLASS -> JsonObject(
            descriptor.elementNames.zip(descriptor.elementDescriptors.map(::sample)).toMap(),
        )
        PrimitiveKind.BOOLEAN -> JsonPrimitive(true)
        PrimitiveKind.INT, PrimitiveKind.LONG -> JsonPrimitive(7)
        PrimitiveKind.FLOAT, PrimitiveKind.DOUBLE -> JsonPrimitive(1.5)
        PrimitiveKind.STRING -> JsonPrimitive("x")
        // 任意的 JSON
        else -> if (descriptor.isAnyJson) JsonPrimitive("x") else error("不知道怎么写 ${descriptor.serialName}（$kind）")
    }

    private fun names(): Map<String, Set<String>> = TEXT_NAMES + mutableMapOf<String, Set<String>>().also { found ->
        FILES.values.forEach { collectEnums(it.descriptor, found) }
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
        // 里面套着自己
        if (descriptor.isAnyJson) return
        if (descriptor.kind == SerialKind.ENUM) {
            into[descriptor.serialName.removeSuffix("?")] = descriptor.elementNames.toSet()
        } else {
            descriptor.elementDescriptors.forEach { collectEnums(it, into) }
        }
    }

    private val SerialDescriptor.isAnyJson: Boolean get() = serialName.startsWith("kotlinx.serialization.json.")

    private fun resource(version: String, name: String): String =
        checkNotNull(javaClass.getResource("/$version/$name.json")) { "没有 $version 的 $name.json" }.readText()

    private companion object {
        val FILES: Map<String, KSerializer<*>> = mapOf(
            "sessions" to StoredSessions.serializer(),
            "playback_settings" to PlaybackSettings.serializer(),
            "font_rules" to StoredFontRules.serializer(),
            "home_layout" to StoredHomeLayouts.serializer(),
            "library_views" to StoredLibraryViews.serializer(),
            "rewatches" to StoredAccountLists.serializer(Rewatch.serializer()),
            "search_history" to StoredAccountLists.serializer(String.serializer()),
            "stopped_reports" to StoredStops.serializer(),
            "settings_sync" to StoredSync.serializer(),
            "playback_memory" to PlaybackMemory.serializer(),
            "exported_settings" to SettingsFile.serializer(),
            "local_subtitles" to StoredSubtitles.serializer(),
            "dropped_series" to StoredAccountLists.serializer(DroppedSeries.serializer()),
            "library_visits" to StoredAccountLists.serializer(LibraryVisit.serializer()),
        )

        /** 各个正式版有哪些文件。 */
        val VERSIONS: Map<String, Set<String>> = mapOf(
            "v0.22.0" to FILES.keys - setOf("dropped_series", "library_visits"),
            "v0.31.0" to FILES.keys,
            "v0.39.0" to FILES.keys,
        )

        /** 当作普通文字存着的名字，从格式里看不出来。 */
        val TEXT_NAMES: Map<String, Set<String>> = mapOf(
            "RemoteAction" to RemoteAction.entries.map { it.name }.toSet(),
            "HomeRowKeys" to
                with(HomeRowKeys) { setOf(CONTINUE_WATCHING, NEXT_UP, FAVORITES, SUGGESTIONS, latest("x")) },
        )
    }
}
