package io.github.gladtbam.koi.core.data.subtitles

import java.nio.charset.Charset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SubtitleTextTest {

    @get:Rule
    val folder = TemporaryFolder()

    /** 认出编码、转成 UTF-8 以后的文字；不是文字时为 null。 */
    private fun decode(bytes: ByteArray): String? {
        val source = folder.newFile().apply { writeBytes(bytes) }
        val encoding = SubtitleText.detect(source) ?: return null
        val target = folder.newFile()
        SubtitleText.writeUtf8(source, encoding, target)
        assertEquals(target.readText().take(200), encoding.head.take(200))
        return target.readText()
    }

    private val simplified = "1\n00:00:01,000 --> 00:00:03,500\n你们怎么会在这里？我以为你已经回去了。\n\n" +
        "2\n00:00:04,000 --> 00:00:06,000\n没什么，就是想来看看。\n"
    private val traditional = "1\n00:00:01,000 --> 00:00:03,500\n你們怎麼會在這裡？我以為你已經回去了。\n\n" +
        "2\n00:00:04,000 --> 00:00:06,000\n沒什麼，就是想來看看。\n"
    private val japanese = "1\n00:00:01,000 --> 00:00:03,500\nどうしてここにいるの？もう帰ったと思ってた。\n"

    @Test
    fun `各种编码的字幕都解得出来`() {
        assertEquals(simplified, decode(simplified.toByteArray(Charset.forName("GBK"))))
        assertEquals(traditional, decode(traditional.toByteArray(Charset.forName("Big5"))))
        assertEquals(japanese, decode(japanese.toByteArray(Charset.forName("Shift_JIS"))))
        assertEquals(simplified, decode(simplified.toByteArray()))
        assertEquals(simplified, decode("\uFEFF$simplified".toByteArray()))
        assertEquals(simplified, decode("\uFEFF$simplified".toByteArray(Charsets.UTF_16LE)))
        assertEquals(traditional, decode("\uFEFF$traditional".toByteArray(Charsets.UTF_16BE)))
        assertEquals(simplified, decode(simplified.toByteArray(Charsets.UTF_16LE)))
    }

    @Test
    fun `简日双语的 GBK 字幕不会当成日文编码`() {
        val dual = "1\n00:00:01,000 --> 00:00:03,500\n为什么你会在这里\nどうしてここにいるの\n"
        assertEquals(dual, decode(dual.toByteArray(Charset.forName("GBK"))))
    }

    @Test
    fun `每句都差不多、常用字少的 GBK 字幕不会当成韩文`() {
        val text = (1..50).joinToString("") { "$it\n00:00:01,000 --> 00:00:03,500\n手机传来的简体字幕，第 $it 句\n\n" }
        assertEquals(text, decode(text.toByteArray(Charset.forName("GBK"))))
    }

    @Test
    fun `繁体 GBK 和韩文也认得`() {
        assertEquals(traditional, decode(traditional.toByteArray(Charset.forName("GBK"))))
        val korean = "1\n00:00:01,000 --> 00:00:03,500\n왜 여기 있는 거야? 벌써 돌아간 줄 알았어.\n"
        assertEquals(korean, decode(korean.toByteArray(Charset.forName("EUC-KR"))))
    }

    @Test
    fun `西欧文字按 windows-1252`() {
        val french = "1\n00:00:01,000 --> 00:00:03,500\nPourquoi es-tu là ? Je croyais que tu étais rentré.\n"
        assertEquals(french, decode(french.toByteArray(Charset.forName("windows-1252"))))
    }

    /** 大约和一集一样长的字幕。 */
    private fun long(line: String) = (1..60).joinToString("") { "$it\n00:00:01,000 --> 00:00:03,500\n$line\n\n" }

    @Test
    fun `坏了一个字节、最后一个字被截断的，别的字照样解得出来`() {
        for (charset in listOf("UTF-8", "GBK", "Shift_JIS", "Big5").map(Charset::forName)) {
            val line = when (charset.name()) {
                "Shift_JIS" -> "どうしてここにいるの？もう帰ったと思ってた。"
                "Big5" -> "你們怎麼會在這裡？我以為你已經回去了。"
                else -> "你们怎么会在这里？我以为你已经回去了。"
            }
            val text = long(line)
            val broken = text.toByteArray(charset).also { it[it.size / 2 - it.size / 2 % 2] = 0xFF.toByte() }
            val decoded = decode(broken)!!
            assertTrue("$charset：$decoded", decoded.split(line).size > 58)
            val cut = (text + line.last { it.code > 0x80 && it != '。' && it != '？' }).toByteArray(charset)
            assertTrue("$charset 截断", decode(cut.copyOf(cut.size - 1))!!.startsWith(text))
        }
    }

    @Test
    fun `UTF-8 的字幕里本来就有 � 的，不当作坏了`() {
        for (line in listOf("你们\uFFFD么会\uFFFD这里？", "Fi\uFFFDne.")) {
            val file = folder.newFile().apply { writeText(long(line)) }
            val encoding = SubtitleText.detect(file)!!
            assertEquals(Charsets.UTF_8 to false, encoding.charset to encoding.damaged)
            assertEquals(long(line), decode(file.readBytes()))
        }
    }

    @Test
    fun `坏了的 UTF-8 写出来仍是正确的 UTF-8`() {
        val source = folder.newFile().apply { writeBytes(long("你们怎么会在这里").toByteArray() + 0xE4.toByte()) }
        val target = folder.newFile()
        SubtitleText.writeUtf8(source, SubtitleText.detect(source)!!, target)
        Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(target.readBytes()))
    }

    @Test
    fun `西欧文字里的几个重音字母不会当成坏了的 UTF-8`() {
        val text = long("Il est là-bas.")
        assertEquals(text, decode(text.toByteArray(Charset.forName("windows-1252"))))
        val single = "1\n00:00:01,000 --> 00:00:03,500\nCafé\n"
        assertEquals(single, decode(single.toByteArray(Charset.forName("windows-1252"))))
    }

    @Test
    fun `二进制文件不当文字`() {
        assertNull(decode(byteArrayOf(0x7F, 'E'.code.toByte(), 0, 0, 1, 2, 3, 0, 9, 8, 7, 0, 5, 5, 5, 5, 5, 5)))
    }

    @Test
    fun `开头是文字、后面夹着二进制的也不当文字`() {
        assertNull(decode(simplified.repeat(300).toByteArray(Charset.forName("GBK")) + byteArrayOf(0, 1, 2, 0)))
    }

    @Test
    fun `很长的文件后面才有中文也认得`() {
        val text = (1..3_000).joinToString("") { "$it\n00:00:01,000 --> 00:00:03,500\nOK\n\n" } + simplified
        assertEquals(text, decode(text.toByteArray(Charset.forName("GBK"))))
        assertEquals(text, decode("\uFEFF$text".toByteArray()))
    }

    @Test
    fun `按内容认格式`() {
        assertEquals("srt", SubtitleText.formatOf(simplified))
        assertEquals("vtt", SubtitleText.formatOf("WEBVTT\n\n00:01.000 --> 00:02.000\nhi"))
        assertEquals("ass", SubtitleText.formatOf("[Script Info]\nScriptType: v4.00+\n[V4+ Styles]\n"))
        assertEquals("ssa", SubtitleText.formatOf("[Script Info]\nScriptType: v4.00\n[V4 Styles]\n"))
        assertNull(SubtitleText.formatOf("第一章\n很久很久以前……"))
        assertNull(SubtitleText.formatOf("<html><body>404</body></html>"))
        assertTrue(SubtitleText.isSup("PG\u0000".toByteArray()))
    }
}
