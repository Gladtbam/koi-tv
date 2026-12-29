package io.github.gladtbam.koi.core.data.fonts

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream

/** 测试用的最小字体：只有一个名字表，[family] 写成英文的字体名。 */
internal fun testFont(family: String, style: String = "Regular"): ByteArray {
    val names = listOf(1 to family, 2 to style)
    val strings = names.map { it.second.toByteArray(Charsets.UTF_16BE) }
    val bytes = ByteArrayOutputStream()
    DataOutputStream(bytes).run {
        writeInt(0x00010000)
        writeShort(1)
        writeShort(0)
        writeShort(0)
        writeShort(0)
        writeInt(0x6E616D65)
        writeInt(0)
        writeInt(12 + 16)
        writeInt(0)
        writeShort(0)
        writeShort(names.size)
        writeShort(6 + 12 * names.size)
        var offset = 0
        names.forEachIndexed { i, (nameId, _) ->
            writeShort(3)
            writeShort(1)
            writeShort(0x0409)
            writeShort(nameId)
            writeShort(strings[i].size)
            writeShort(offset)
            offset += strings[i].size
        }
        strings.forEach { write(it) }
    }
    return bytes.toByteArray()
}
