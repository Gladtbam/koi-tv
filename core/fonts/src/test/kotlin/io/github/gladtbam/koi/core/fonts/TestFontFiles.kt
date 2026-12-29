package io.github.gladtbam.koi.core.fonts

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream

/** 名字表里的一条：平台、语言、名字编号、文字。 */
internal data class Name(val platform: Int, val language: Int, val nameId: Int, val text: String)

internal fun win(language: Int, nameId: Int, text: String) = Name(3, language, nameId, text)

private fun table(tag: String, write: DataOutputStream.() -> Unit): Pair<Int, ByteArray> {
    val bytes = ByteArrayOutputStream()
    DataOutputStream(bytes).write()
    return tag.fold(0) { value, char -> value shl 8 or char.code } to bytes.toByteArray()
}

/** 写着字有多粗的 OS/2 表，只有开头几项。 */
internal fun weightTable(weight: Int) = table("OS/2") {
    writeShort(4)
    writeShort(500)
    writeShort(weight)
}

/** 可变字体的 fvar 表：能调的每一项和它的范围。 */
internal fun variationTable(vararg axes: Pair<String, IntRange>) = table("fvar") {
    writeInt(0x00010000)
    writeShort(16)
    writeShort(2)
    writeShort(axes.size)
    writeShort(20)
    writeShort(0)
    writeShort(0)
    axes.forEach { (tag, range) ->
        writeBytes(tag)
        writeInt(range.first shl 16)
        writeInt(range.first shl 16)
        writeInt(range.last shl 16)
        writeShort(0)
        writeShort(256)
    }
}

/** 只有名字表和 [tables] 的最小字体，从 [base] 偏移处开始算（字体集里每个字形的位置不同）。 */
internal fun face(
    names: List<Name>,
    base: Int = 0,
    version: Int = 0x00010000,
    tables: Map<Int, ByteArray> = emptyMap(),
): ByteArray {
    val strings = names.map {
        if (it.platform == 1) it.text.toByteArray(Charsets.ISO_8859_1) else it.text.toByteArray(Charsets.UTF_16BE)
    }
    val tableOffset = base + 12 + 16 * (1 + tables.size)
    val nameBytes = 6 + 12 * names.size + strings.sumOf { it.size }
    val bytes = ByteArrayOutputStream()
    DataOutputStream(bytes).run {
        writeInt(version)
        writeShort(1 + tables.size)
        writeShort(0)
        writeShort(0)
        writeShort(0)
        writeInt(0x6E616D65)
        writeInt(0)
        writeInt(tableOffset)
        writeInt(0)
        var next = tableOffset + nameBytes
        tables.forEach { (tag, table) ->
            writeInt(tag)
            writeInt(0)
            writeInt(next)
            writeInt(table.size)
            next += table.size
        }
        writeShort(0)
        writeShort(names.size)
        writeShort(6 + 12 * names.size)
        var offset = 0
        names.forEachIndexed { i, name ->
            writeShort(name.platform)
            writeShort(if (name.platform == 1) 0 else 1)
            writeShort(name.language)
            writeShort(name.nameId)
            writeShort(strings[i].size)
            writeShort(offset)
            offset += strings[i].size
        }
        strings.forEach { write(it) }
        tables.values.forEach { write(it) }
    }
    return bytes.toByteArray()
}

/** 字体集，每个字形有自己的名字。 */
internal fun collection(vararg faces: List<Name>): ByteArray {
    val header = 12 + 4 * faces.size
    val offsets = faces.runningFold(header) { offset, names -> offset + face(names).size }
    val bytes = ByteArrayOutputStream()
    DataOutputStream(bytes).run {
        writeInt(0x74746366)
        writeInt(0x00010000)
        writeInt(faces.size)
        faces.indices.forEach { writeInt(offsets[it]) }
        faces.forEachIndexed { i, names -> write(face(names, base = offsets[i])) }
    }
    return bytes.toByteArray()
}
