package io.github.gladtbam.koi.core.data

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.StructureKind
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/** 一组设置里有哪几项，写进导出的文件，导入时才知道那个版本有什么。自己又分几小项的，小项写成“大项.小项”。 */
@OptIn(ExperimentalSerializationApi::class)
internal fun SerialDescriptor.fieldPaths(prefix: String = ""): Set<String> = (0 until elementsCount).flatMap { index ->
    val path = prefix + getElementName(index)
    val parts = getElementDescriptor(index)
    if (parts.kind == StructureKind.CLASS) parts.fieldPaths("$path.") + path else setOf(path)
}.toSet()

/**
 * [imported] 里导出它的版本还没有的几项（[missing]，写法见 [fieldPaths]），读出来是默认值，不是那台电视上选的，
 * 所以留着这台电视自己的 [own]。
 */
internal fun <T> keepMissing(serializer: KSerializer<T>, own: T, imported: T, missing: Set<String>): T {
    // 只写和默认不同的。没改过的不用换：有的默认值跟着别的项走（HDR 画面的字幕亮度），这时该跟着导入的
    val changed = StoredJson.encodeToJsonElement(serializer, own).jsonObject
    val fields = AllFields.encodeToJsonElement(serializer, imported).jsonObject
    return AllFields.decodeFromJsonElement(serializer, fields.withOwn(changed, missing, prefix = ""))
}

private fun JsonObject.withOwn(own: JsonObject, missing: Set<String>, prefix: String): JsonObject = JsonObject(
    mapValues { (name, value) ->
        val mine = own[name]
        when {
            mine == null -> value
            prefix + name in missing -> mine
            value is JsonObject && mine is JsonObject -> value.withOwn(mine, missing, "$prefix$name.")
            else -> value
        }
    },
)

/** 和默认值相同的也写出来。 */
internal val AllFields = Json(StoredJson) { encodeDefaults = true }
