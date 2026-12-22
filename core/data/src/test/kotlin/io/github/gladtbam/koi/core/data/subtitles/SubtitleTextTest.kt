package io.github.gladtbam.koi.core.data.subtitles

import java.nio.charset.Charset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SubtitleTextTest {

    private val simplified = "1\n00:00:01,000 --> 00:00:03,500\n你们怎么会在这里？我以为你已经回去了。\n\n" +
        "2\n00:00:04,000 --> 00:00:06,000\n没什么，就是想来看看。\n"
    private val traditional = "1\n00:00:01,000 --> 00:00:03,500\n你們怎麼會在這裡？我以為你已經回去了。\n\n" +
        "2\n00:00:04,000 --> 00:00:06,000\n沒什麼，就是想來看看。\n"
    private val japanese = "1\n00:00:01,000 --> 00:00:03,500\nどうしてここにいるの？もう帰ったと思ってた。\n"

    @Test
    fun `各种编码的字幕都解得出来`() {
        assertEquals(simplified, SubtitleText.decode(simplified.toByteArray(Charset.forName("GBK"))))
        assertEquals(traditional, SubtitleText.decode(traditional.toByteArray(Charset.forName("Big5"))))
        assertEquals(japanese, SubtitleText.decode(japanese.toByteArray(Charset.forName("Shift_JIS"))))
        assertEquals(simplified, SubtitleText.decode(simplified.toByteArray()))
        assertEquals(simplified, SubtitleText.decode("\uFEFF$simplified".toByteArray()))
        assertEquals(simplified, SubtitleText.decode("\uFEFF$simplified".toByteArray(Charsets.UTF_16LE)))
        assertEquals(traditional, SubtitleText.decode("\uFEFF$traditional".toByteArray(Charsets.UTF_16BE)))
        assertEquals(simplified, SubtitleText.decode(simplified.toByteArray(Charsets.UTF_16LE)))
    }

    @Test
    fun `简日双语的 GBK 字幕不会当成日文编码`() {
        val dual = "1\n00:00:01,000 --> 00:00:03,500\n为什么你会在这里\nどうしてここにいるの\n"
        assertEquals(dual, SubtitleText.decode(dual.toByteArray(Charset.forName("GBK"))))
    }

    @Test
    fun `每句都差不多、常用字少的 GBK 字幕不会当成韩文`() {
        val text = (1..50).joinToString("") { "$it\n00:00:01,000 --> 00:00:03,500\n手机传来的简体字幕，第 $it 句\n\n" }
        assertEquals(text, SubtitleText.decode(text.toByteArray(Charset.forName("GBK"))))
    }

    @Test
    fun `繁体 GBK 和韩文也认得`() {
        assertEquals(traditional, SubtitleText.decode(traditional.toByteArray(Charset.forName("GBK"))))
        val korean = "1\n00:00:01,000 --> 00:00:03,500\n왜 여기 있는 거야? 벌써 돌아간 줄 알았어.\n"
        assertEquals(korean, SubtitleText.decode(korean.toByteArray(Charset.forName("EUC-KR"))))
    }

    @Test
    fun `西欧文字按 windows-1252`() {
        val french = "1\n00:00:01,000 --> 00:00:03,500\nPourquoi es-tu là ? Je croyais que tu étais rentré.\n"
        assertEquals(french, SubtitleText.decode(french.toByteArray(Charset.forName("windows-1252"))))
    }

    @Test
    fun `二进制文件不当文字`() {
        assertNull(SubtitleText.decode(byteArrayOf(0x7F, 'E'.code.toByte(), 0, 0, 1, 2, 3, 0, 9, 8, 7, 0, 5, 5, 5, 5, 5, 5)))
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
