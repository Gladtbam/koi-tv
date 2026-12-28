package io.github.gladtbam.koi.core.fonts

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream

/** 名字表里的一条：平台、语言、名字编号、文字。 */
internal data class Name(val platform: Int, val language: Int, val nameId: Int, val text: String)

internal fun win(language: Int, nameId: Int, text: String) = Name(3, language, nameId, text)

/** 只有名字表的最小字体，名字表从 [base] 偏移处开始算（字体集里每个字形的位置不同）。 */
internal fun face(names: List<Name>, base: Int = 0, version: Int = 0x00010000): ByteArray {
    val strings = names.map {
        if (it.platform == 1) it.text.toByteArray(Charsets.ISO_8859_1) else it.text.toByteArray(Charsets.UTF_16BE)
    }
    val tableOffset = base + 12 + 16
    val bytes = ByteArrayOutputStream()
    DataOutputStream(bytes).run {
        writeInt(version)
        writeShort(1)
        writeShort(0); writeShort(0); writeShort(0)
        writeInt(0x6E616D65); writeInt(0); writeInt(tableOffset); writeInt(0)
        writeShort(0)
        writeShort(names.size)
        writeShort(6 + 12 * names.size)
        var offset = 0
        names.forEachIndexed { i, name ->
            writeShort(name.platform); writeShort(if (name.platform == 1) 0 else 1)
            writeShort(name.language); writeShort(name.nameId)
            writeShort(strings[i].size); writeShort(offset)
            offset += strings[i].size
        }
        strings.forEach { write(it) }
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
