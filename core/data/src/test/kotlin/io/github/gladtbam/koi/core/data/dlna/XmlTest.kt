package io.github.gladtbam.koi.core.data.dlna

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class XmlTest {

    @Test
    fun `去掉命名空间前缀，还原转义`() {
        val root = XmlReader.parse(
            """<?xml version="1.0"?><!-- 注释 --><a:Root xmlns:a="urn:a" xmlns:title="x" a:Kind='1 &lt; 2'>
            <b>一 &amp; 二 &#65;&#x4E2D;</b><c/><d><![CDATA[<原样>&amp;]]></d></a:Root>""",
        )!!
        assertEquals("Root", root.name)
        assertEquals(mapOf("Kind" to "1 < 2"), root.attributes)
        assertEquals("一 & 二 A中", root.child("b")?.text)
        assertEquals("", root.child("C")?.text)
        assertEquals("<原样>&amp;", root.child("d")?.text)
    }

    @Test
    fun `地址里没转义的 & 当作普通文字`() {
        val url = XmlReader.parse("<u>http://a/v.mp4?x=1&y=2&amp;z=3&copy;&;</u>")?.text
        assertEquals("http://a/v.mp4?x=1&y=2&z=3&copy;&;", url)
        // 太长的不是转义；正好 8 个字的还是
        assertEquals("&abcdefghi;中", XmlReader.parse("<u>&abcdefghi;&#x04E2D;</u>")?.text)
    }

    @Test
    fun `有 DOCTYPE 的整个不要`() {
        assertNull(XmlReader.parse("""<!DOCTYPE a [<!ENTITY x SYSTEM "file:///etc/passwd">]><a>&x;</a>"""))
        assertNull(XmlReader.parse("""<?xml version="1.0"?><!DOCTYPE a><a/>"""))
        assertNull(XmlReader.parse("""<a><!ENTITY x "y"></a>"""))
        // 自定义的实体不展开
        assertEquals("&x;", XmlReader.parse("<a>&x;</a>")?.text)
    }

    @Test
    fun `写坏的、层数太多的、元素和属性太多的都不要`() {
        listOf(
            "", "文字", "<a>", "<a></b>", "<a", "<a b></a>", "<a b=c></a>", "<a b='1></a>", "</a>", "<a><![CDATA[x</a>",
            "<a><!-- </a>",
        )
            .forEach { assertNull(it, XmlReader.parse(it)) }
        assertNotNull(XmlReader.parse("<a>".repeat(20) + "</a>".repeat(20)))
        assertNull(XmlReader.parse("<a>".repeat(5_000) + "</a>".repeat(5_000)))
        assertNull(XmlReader.parse("<r>" + "<a/>".repeat(5_000) + "</r>"))
        assertNotNull(XmlReader.parse("<a" + " b=\"\"".repeat(60) + "/>"))
        assertNull(XmlReader.parse("<a" + " b=\"\"".repeat(100) + "/>"))
    }

    @Test
    fun `不合法的字符引用原样留着`() {
        assertEquals("&#xFFFFFFF;&#-1;&#x;", XmlReader.parse("<a>&#xFFFFFFF;&#-1;&#x;</a>")?.text)
    }

    @Test
    fun `写出去的都转义，XML 里不能有的字符去掉`() {
        assertEquals("&lt;a href=&quot;x&quot;&gt; &amp; &apos;", xmlEscape("<a href=\"x\"> & '"))
        assertEquals("片名😀\n", xmlEscape("片\u0000名\u001B😀\uD83D\n\uFFFE"))
        val odd = "</u:x>]]><!-- \"' &amp;"
        assertEquals(odd, XmlReader.parse("<a b=\"${xmlEscape(odd)}\">${xmlEscape(odd)}</a>")?.text)
        assertEquals(odd, XmlReader.parse("<a b=\"${xmlEscape(odd)}\"/>")?.attributes?.get("b"))
    }
}
