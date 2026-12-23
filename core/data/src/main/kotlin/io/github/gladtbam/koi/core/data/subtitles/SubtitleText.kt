package io.github.gladtbam.koi.core.data.subtitles

import java.io.File
import java.io.InputStream
import java.io.InputStreamReader
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/** 认出来的文字编码。[markBytes] 是开头的 BOM 有多少字节，[head] 是解出来的开头一段，用来认格式。 */
internal class SubtitleEncoding(val charset: Charset, val markBytes: Int, val head: String)

/**
 * 认出字幕文件的格式和文字编码。播放器只认 UTF-8，网上的字幕常常是 GBK、Big5 或 UTF-16。
 *
 * 都是一边读一边处理：带内嵌字体的 ASS 有十几 MB，解成文字又要大几倍，播放时盒子的内存放不下。
 */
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

    /** 看着不像文字（二进制文件）时返回 null。 */
    fun detect(file: File): SubtitleEncoding? {
        val start = ByteArray(HEAD_CHARS)
        val sample = start.copyOf(file.inputStream().use { input -> input.readUpTo(start) })
        val marked = byteOrderMark(sample)
        val utf16 = if (marked == null) utf16WithoutMark(sample) else null
        if (marked != null || utf16 != null) {
            val (charset, markBytes) = marked ?: (checkNotNull(utf16) to 0)
            return scan(file, charset, markBytes, strict = false)?.let { SubtitleEncoding(charset, markBytes, it.head) }
        }
        scan(file, Charsets.UTF_8)?.let { return SubtitleEncoding(Charsets.UTF_8, 0, it.head) }
        val best = LEGACY_CHARSETS
            .mapNotNull { name ->
                val charset = Charset.forName(name)
                scan(file, charset)?.let { found ->
                    val share = if (name == KOREAN) hangulShare(found.letters) else commonShare(found.letters)
                    SubtitleEncoding(charset, 0, found.head) to share
                }
            }
            .maxByOrNull { it.second }
        if (best != null && best.second > MIN_COMMON_SHARE) return best.first
        // 都不像中文、日文、韩文，多半是西欧文字
        val western = Charset.forName("windows-1252")
        return scan(file, western, strict = false)?.let { SubtitleEncoding(western, 0, it.head) }
    }

    /** 把 [encoding] 编码的 [from] 转成不带 BOM 的 UTF-8，写到 [to]。 */
    fun writeUtf8(from: File, encoding: SubtitleEncoding, to: File) {
        from.inputStream().use { input ->
            input.skipFully(encoding.markBytes)
            to.outputStream().use { output ->
                if (encoding.charset == Charsets.UTF_8) {
                    input.copyTo(output)
                } else {
                    output.writer().use { writer -> input.reader(encoding.charset).copyTo(writer) }
                }
            }
        }
    }

    /** 整个文件按一种编码读下来看到的：开头一段，和前面的一些非英文字，用来猜是不是这种编码。 */
    private class Scan(val head: String, val letters: String)

    /** 按 [charset] 从头读到尾。[strict] 时有解不出来的字就返回 null；文字里不会有 0，有就不是文字，也返回 null。 */
    private fun scan(file: File, charset: Charset, markBytes: Int = 0, strict: Boolean = true): Scan? {
        val onError = if (strict) CodingErrorAction.REPORT else CodingErrorAction.REPLACE
        val decoder = charset.newDecoder().onMalformedInput(onError).onUnmappableCharacter(onError)
        val head = StringBuilder()
        val letters = StringBuilder()
        return try {
            file.inputStream().use { input ->
                input.skipFully(markBytes)
                val reader = InputStreamReader(input, decoder)
                val buffer = CharArray(DEFAULT_BUFFER_SIZE)
                while (true) {
                    val read = reader.read(buffer)
                    if (read < 0) break
                    if (head.length < HEAD_CHARS) head.append(buffer, 0, read)
                    for (index in 0 until read) {
                        val char = buffer[index]
                        if (char == '\u0000') return null
                        if (char.code >= 0x80 && letters.length < SAMPLE_CHARS) letters.append(char)
                    }
                }
            }
            Scan(head.toString(), letters.toString())
        } catch (_: CharacterCodingException) {
            null
        }
    }

    private fun InputStream.readUpTo(buffer: ByteArray): Int {
        var filled = 0
        while (filled < buffer.size) {
            val read = read(buffer, filled, buffer.size - filled)
            if (read < 0) break
            filled += read
        }
        return filled
    }

    /** [InputStream.skip] 可能少跳，BOM 只有两三个字节，直接读掉。 */
    private fun InputStream.skipFully(count: Int) {
        readUpTo(ByteArray(count))
    }

    /** 开头的 BOM 表示的编码，和它有多少字节。 */
    private fun byteOrderMark(bytes: ByteArray): Pair<Charset, Int>? {
        fun at(index: Int) = bytes.getOrNull(index)?.toInt()?.and(0xFF)
        return when {
            at(0) == 0xEF && at(1) == 0xBB && at(2) == 0xBF -> Charsets.UTF_8 to 3
            at(0) == 0xFF && at(1) == 0xFE -> Charsets.UTF_16LE to 2
            at(0) == 0xFE && at(1) == 0xFF -> Charsets.UTF_16BE to 2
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

    /**
     * 非英文的字 [letters] 里常用字、假名占多少。用错了编码也常常解得出来（Big5 的文件几乎都能当 GBK 读），
     * 但解出来的是生僻字，常用字很少；日文按错的编码会解出一串半角片假名，倒扣。
     */
    private fun commonShare(letters: String): Double {
        if (letters.isEmpty()) return 0.0
        val common = letters.sumOf { char ->
            when (char) {
                in '\u3041'..'\u30FF', in COMMON_HAN -> 1
                in '\uFF61'..'\uFF9F' -> -1
                else -> 0
            }.toInt()
        }
        return common.toDouble() / letters.length
    }

    /**
     * 韩文字幕几乎全是谚文，不夹汉字。GBK 的中文也能当 EUC-KR 解出来，是谚文和汉字混在一起的乱码，
     * 所以汉字多于百分之几就不是韩文。
     */
    private fun hangulShare(letters: String): Double {
        if (letters.isEmpty()) return 0.0
        val hanja = letters.count { it in '\u4E00'..'\u9FFF' || it in '\uF900'..'\uFAFF' }
        if (hanja > letters.length * MAX_HANJA_SHARE) return 0.0
        return letters.count { it in '\uAC00'..'\uD7A3' }.toDouble() / letters.length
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
