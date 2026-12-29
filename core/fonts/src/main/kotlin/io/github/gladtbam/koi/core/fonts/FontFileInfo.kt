package io.github.gladtbam.koi.core.fonts

import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

/** 字体文件里的一个字形（TTC 字体集里有好几个）。 */
data class FontFace(
    /** 字体名，优先用中文、日文、英文的写法。 */
    val family: String,
    /** 粗细、斜体之类，比如 Regular、Bold。 */
    val style: String?,
    /** 文件里写的粗细，100 到 900；没写时为 null。有的字体写得不对。 */
    val weight: Int? = null,
    /** 可变字体能调的粗细，400 是常规、700 是粗体；不是可变字体时为 null。不调的话是文件里定的那种，常常是最细的。 */
    val weights: IntRange? = null,
    /** 它所有的名字，各种语言的字体名、全名和 PostScript 名都在里面。字幕里写的可能是其中任何一个。 */
    val names: Set<String> = emptySet(),
)

/**
 * 字体文件的格式和里面各个字形的名字。只读文件头、名字表和粗细，不把整个文件读进内存。
 *
 * 支持 TrueType、OpenType（CFF）和 TTC/OTC 字体集，正好是 libass 用的 FreeType 能直接读的格式；
 * WOFF/WOFF2 是网页用的压缩格式，不支持。
 */
data class FontFileInfo(val faces: List<FontFace>) {

    companion object {
        /** 字体集最多读这么多个字形的名字，防止损坏的文件写了个很大的数。 */
        private const val MAX_FACES = 64

        /** 一个字形的表最多这么多，正常的只有几十张。坏文件里能写到六万多，字体集里每个字形都要读一遍。 */
        private const val MAX_TABLES = 512

        /** 名字表最多看这么多条记录。 */
        private const val MAX_NAME_RECORDS = 2_000

        /** 比这还长的不是字体名；每条最多能写 64 KB，坏文件里两千条都这么长就是一百多 MB。 */
        private const val MAX_NAME_BYTES = 1_024

        /** 文件开头四个字节。 */
        private const val TAG_TRUETYPE = 0x00010000
        private const val TAG_OPENTYPE = 0x4F54544F // OTTO
        private const val TAG_APPLE_TRUE = 0x74727565 // true
        private const val TAG_COLLECTION = 0x74746366 // ttcf
        private const val TAG_NAME = 0x6E616D65 // name
        private const val TAG_VARIATIONS = 0x66766172 // fvar
        private const val TAG_METRICS = 0x4F532F32 // OS/2
        private const val AXIS_WEIGHT = 0x77676874 // wght

        /** 可变字体最多看这么多种参数，正常的只有几种。 */
        private const val MAX_AXES = 64

        private const val NAME_FAMILY = 1
        private const val NAME_SUBFAMILY = 2
        private const val NAME_FULL = 4
        private const val NAME_POSTSCRIPT = 6
        private const val NAME_TYPOGRAPHIC_FAMILY = 16
        private const val NAME_TYPOGRAPHIC_SUBFAMILY = 17

        private const val PLATFORM_UNICODE = 0
        private const val PLATFORM_MAC = 1
        private const val PLATFORM_WINDOWS = 3

        /** Windows 平台的语言，越靠前越优先：简体中文、繁体中文（台湾、香港）、日文、韩文、英文。 */
        private val LANGUAGE_ORDER = listOf(0x0804, 0x0404, 0x0C04, 0x0411, 0x0412, 0x0409)

        /** 文件开头四个字节是不是字体文件。 */
        fun isFontHeader(header: Int): Boolean =
            header == TAG_TRUETYPE || header == TAG_OPENTYPE || header == TAG_APPLE_TRUE || header == TAG_COLLECTION

        /** 读不了或者不是支持的字体时返回 null。 */
        fun read(file: File): FontFileInfo? = try {
            RandomAccessFile(file, "r").use { read(it) }
        } catch (_: IOException) {
            null
        }

        private fun read(file: RandomAccessFile): FontFileInfo? {
            val header = file.readInt()
            if (!isFontHeader(header)) return null
            val offsets = if (header == TAG_COLLECTION) {
                file.readInt() // 版本
                val count = file.readInt()
                if (count !in 1..MAX_FACES) return null
                List(count) { file.readInt().toLong() and 0xFFFFFFFFL }
            } else {
                listOf(0L)
            }
            val faces = offsets.map { readFace(file, it) ?: return null }
            return FontFileInfo(faces)
        }

        private fun readFace(file: RandomAccessFile, offset: Long): FontFace? {
            file.seek(offset)
            if (!isFontHeader(file.readInt())) return null
            val tableCount = file.readUnsignedShort()
            if (tableCount > MAX_TABLES) return null
            file.skipFully(6)
            var nameOffset = -1L
            var variationsOffset = -1L
            var metricsOffset = -1L
            repeat(tableCount) {
                val tag = file.readInt()
                file.readInt() // 校验和
                val tableOffset = file.readInt().toLong() and 0xFFFFFFFFL
                file.readInt() // 长度
                if (tag == TAG_NAME) nameOffset = tableOffset
                if (tag == TAG_VARIATIONS) variationsOffset = tableOffset
                if (tag == TAG_METRICS) metricsOffset = tableOffset
            }
            if (nameOffset < 0) return null
            val names = readNames(file, nameOffset)
            val family = names.best(NAME_TYPOGRAPHIC_FAMILY) ?: names.best(NAME_FAMILY) ?: return null
            val style = names.best(NAME_TYPOGRAPHIC_SUBFAMILY) ?: names.best(NAME_SUBFAMILY)
            return FontFace(
                family = family,
                style = style,
                weight = optional(metricsOffset) { readWeight(file, it) },
                weights = optional(variationsOffset) { readWeights(file, it) },
                names = names.map { it.text }.toSet(),
            )
        }

        /** 读可有可无的一张表：没有、坏了时为 null，不影响别的。 */
        private fun <T> optional(tableOffset: Long, read: (Long) -> T?): T? = try {
            if (tableOffset < 0) null else read(tableOffset)
        } catch (_: IOException) {
            null
        }

        private fun readWeight(file: RandomAccessFile, tableOffset: Long): Int? {
            file.seek(tableOffset + 4) // 版本和平均字宽
            return when (val weight = file.readUnsignedShort()) {
                in 100..1000 -> weight
                // 老字体写的是 1 到 9
                in 1..9 -> weight * 100
                else -> null
            }
        }

        /** 可变字体的粗细能从多少调到多少；不能调粗细时为 null。 */
        private fun readWeights(file: RandomAccessFile, tableOffset: Long): IntRange? {
            file.seek(tableOffset + 4) // 版本
            val axesOffset = tableOffset + file.readUnsignedShort()
            file.readUnsignedShort()
            val count = file.readUnsignedShort().coerceAtMost(MAX_AXES)
            val size = file.readUnsignedShort()
            for (index in 0 until count) {
                file.seek(axesOffset + index * size)
                if (file.readInt() != AXIS_WEIGHT) continue
                // 定点数，高 16 位是整数
                val lightest = file.readInt() shr 16
                file.readInt() // 默认的
                val boldest = file.readInt() shr 16
                return (lightest..boldest).takeIf { it.first in 1..it.last }
            }
            return null
        }

        private class NameRecord(val nameId: Int, val language: Int, val windows: Boolean, val text: String)

        private fun readNames(file: RandomAccessFile, tableOffset: Long): List<NameRecord> {
            file.seek(tableOffset)
            file.readUnsignedShort() // 格式
            val count = file.readUnsignedShort().coerceAtMost(MAX_NAME_RECORDS)
            val stringsOffset = tableOffset + file.readUnsignedShort()
            class Raw(
                val platform: Int,
                val encoding: Int,
                val language: Int,
                val nameId: Int,
                val length: Int,
                val offset: Int,
            )
            val raws = List(count) {
                Raw(
                    platform = file.readUnsignedShort(),
                    encoding = file.readUnsignedShort(),
                    language = file.readUnsignedShort(),
                    nameId = file.readUnsignedShort(),
                    length = file.readUnsignedShort(),
                    offset = file.readUnsignedShort(),
                )
            }
            val wanted = setOf(
                NAME_FAMILY,
                NAME_SUBFAMILY,
                NAME_FULL,
                NAME_POSTSCRIPT,
                NAME_TYPOGRAPHIC_FAMILY,
                NAME_TYPOGRAPHIC_SUBFAMILY,
            )
            return raws.filter { it.nameId in wanted && it.length <= MAX_NAME_BYTES }.mapNotNull { raw ->
                val utf16 = raw.platform == PLATFORM_WINDOWS || raw.platform == PLATFORM_UNICODE
                // Mac 平台只认西文编码，中日韩的 Mac 编码很少见，跳过
                val roman = raw.platform == PLATFORM_MAC && raw.encoding == 0
                if (!utf16 && !roman) return@mapNotNull null
                val bytes = ByteArray(raw.length)
                file.seek(stringsOffset + raw.offset)
                file.readFully(bytes)
                val text = (if (utf16) String(bytes, Charsets.UTF_16BE) else String(bytes, Charsets.ISO_8859_1))
                    .trim { it.isWhitespace() || it == '\u0000' }
                text.takeIf { it.isNotEmpty() }
                    ?.let { NameRecord(raw.nameId, raw.language, raw.platform == PLATFORM_WINDOWS, it) }
            }
        }

        /** 按 [LANGUAGE_ORDER] 选一条；都没有时用 Windows 平台的任意一条，再没有就用别的平台的。 */
        private fun List<NameRecord>.best(nameId: Int): String? {
            val candidates = filter { it.nameId == nameId }
            for (language in LANGUAGE_ORDER) {
                candidates.firstOrNull { it.windows && it.language == language }?.let { return it.text }
            }
            return (candidates.firstOrNull { it.windows } ?: candidates.firstOrNull())?.text
        }

        private fun RandomAccessFile.skipFully(count: Int) {
            if (skipBytes(count) != count) throw EOFException()
        }
    }
}
