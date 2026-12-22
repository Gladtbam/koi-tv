package io.github.gladtbam.koi.core.data.subtitles

import java.io.File
import java.io.InputStreamReader
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/** 认出字幕文件的格式和文字编码。播放器只认 UTF-8，网上的字幕常常是 GBK、Big5 或 UTF-16。 */
internal object SubtitleText {

    /** 按内容认格式，扩展名写错也没关系；不是字幕时返回 null。 */
    fun formatOf(text: String): String? {
        val head = text.take(HEAD_CHARS)
        return when {
            head.contains("[Script Info]", ignoreCase = true) || head.contains("[V4+ Styles]", ignoreCase = true) ||
                head.contains("[V4 Styles]", ignoreCase = true) -> if (head.contains("[V4 Styles]", ignoreCase = true)) "ssa" else "ass"
            head.trimStart().startsWith("WEBVTT") -> "vtt"
            SRT_TIME.containsMatchIn(head) -> "srt"
            else -> null
        }
    }

    /** 图形字幕 SUP（PGS）每一段都以 PG 开头。 */
    fun isSup(header: ByteArray): Boolean = header.size >= 2 && header[0] == 'P'.code.toByte() && header[1] == 'G'.code.toByte()

    /** 解出文字，开头的 BOM 去掉。看着不像文字（二进制文件）时返回 null。 */
    fun decode(bytes: ByteArray): String? {
        val charset = byteOrderMark(bytes) ?: utf16WithoutMark(bytes)
        if (charset != null) return String(bytes, charset).removePrefix("\uFEFF").takeIf(::looksLikeText)
        // 除了 UTF-16，文字里都不会有 0
        if (bytes.any { it == 0.toByte() }) return null
        strictDecode(bytes, Charsets.UTF_8)?.let { return it }
        val best = LEGACY_CHARSETS
            .mapNotNull { name -> strictDecode(bytes, Charset.forName(name))?.let { it to if (name == KOREAN) hangulShare(it) else commonShare(it) } }
            .maxByOrNull { it.second }
        if (best != null && best.second > MIN_COMMON_SHARE) return best.first
        // 都不像中文、日文、韩文，多半是西欧文字
        return String(bytes, Charset.forName("windows-1252"))
    }

    /** 整个文件都是 UTF-8 文字时返回开头一段，否则返回 null。一边读一边看，不整个读进内存。带 BOM 的不算，要去掉 BOM。 */
    fun utf8Head(file: File): String? {
        val decoder = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        val head = StringBuilder()
        return try {
            InputStreamReader(file.inputStream(), decoder).use { reader ->
                val buffer = CharArray(DEFAULT_BUFFER_SIZE)
                while (true) {
                    val read = reader.read(buffer)
                    if (read < 0) break
                    if ((0 until read).any { buffer[it] == '\u0000' }) return null
                    if (head.length < HEAD_CHARS) head.append(buffer, 0, read)
                }
            }
            head.toString().takeUnless { it.startsWith('\uFEFF') }
        } catch (_: CharacterCodingException) {
            null
        }
    }

    private fun byteOrderMark(bytes: ByteArray): Charset? {
        fun at(index: Int) = bytes.getOrNull(index)?.toInt()?.and(0xFF)
        return when {
            at(0) == 0xEF && at(1) == 0xBB && at(2) == 0xBF -> Charsets.UTF_8
            at(0) == 0xFF && at(1) == 0xFE -> Charsets.UTF_16LE
            at(0) == 0xFE && at(1) == 0xFF -> Charsets.UTF_16BE
            else -> null
        }
    }

    /** 没有 BOM 的 UTF-16：字幕里的英文、数字和换行每两个字节就有一个 0。 */
    private fun utf16WithoutMark(bytes: ByteArray): Charset? {
        val sample = minOf(bytes.size, HEAD_CHARS) / 2
        if (sample < 8) return null
        val evenZeros = (0 until sample).count { bytes[it * 2] == 0.toByte() }
        val oddZeros = (0 until sample).count { bytes[it * 2 + 1] == 0.toByte() }
        return when {
            oddZeros > sample / 3 && evenZeros < sample / 20 -> Charsets.UTF_16LE
            evenZeros > sample / 3 && oddZeros < sample / 20 -> Charsets.UTF_16BE
            else -> null
        }
    }

    private fun looksLikeText(text: String): Boolean = '\u0000' !in text.take(HEAD_CHARS)

    private fun strictDecode(bytes: ByteArray, charset: Charset): String? = try {
        charset.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes))
            .toString()
    } catch (_: CharacterCodingException) {
        null
    }

    /**
     * 非英文的字里常用字、假名占多少。用错了编码也常常解得出来（Big5 的文件几乎都能当 GBK 读），
     * 但解出来的是生僻字，常用字很少；日文按错的编码会解出一串半角片假名，倒扣。
     */
    private fun commonShare(text: String): Double {
        var total = 0
        var common = 0
        for (char in text) {
            if (char.code < 0x80) continue
            total++
            when (char) {
                in '\u3041'..'\u30FF', in COMMON_HAN -> common++
                in '\uFF61'..'\uFF9F' -> common--
            }
            if (total >= SAMPLE_CHARS) break
        }
        return if (total == 0) 0.0 else common.toDouble() / total
    }

    /**
     * 韩文字幕几乎全是谚文，不夹汉字。GBK 的中文也能当 EUC-KR 解出来，是谚文和汉字混在一起的乱码，
     * 所以汉字多于百分之几就不是韩文。
     */
    private fun hangulShare(text: String): Double {
        val sample = text.asSequence().filter { it.code >= 0x80 }.take(SAMPLE_CHARS).toList()
        if (sample.isEmpty()) return 0.0
        val hanja = sample.count { it in '\u4E00'..'\u9FFF' || it in '\uF900'..'\uFAFF' }
        if (hanja > sample.size * MAX_HANJA_SHARE) return 0.0
        return sample.count { it in '\uAC00'..'\uD7A3' }.toDouble() / sample.size
    }

    private const val HEAD_CHARS = 16 * 1024
    private const val SAMPLE_CHARS = 20_000
    private const val MIN_COMMON_SHARE = 0.05
    private val SRT_TIME = Regex("""\d{1,2}:\d{2}:\d{2}[,.]\d{1,3}\s*-->\s*\d{1,2}:\d{2}:\d{2}""")
    private const val MAX_HANJA_SHARE = 0.03
    private const val KOREAN = "EUC-KR"
    private val LEGACY_CHARSETS = listOf("GB18030", "Big5", "Shift_JIS", KOREAN)

    /** 对白里最常见的字，简体、繁体和日文都有。 */
    private val COMMON_HAN: Set<Char> = (
        "的一是不了在人有我他这个们中来上大为和国地到以说时要就出会可也你对生能而子那得于着下自之年过发后作里" +
            "这個們來為國說時會對於著過發後裡吧吗嗎呢啊没沒什么麼怎样樣好想知道看见見还還去她它把被让讓给給" +
            "，。？！、…「」『』（）：；" +
            "私俺僕君何今日本気思言行見手前私達事者物間誰"
        ).toSet()
}
