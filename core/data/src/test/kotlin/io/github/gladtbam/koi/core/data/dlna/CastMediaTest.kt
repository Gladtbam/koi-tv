package io.github.gladtbam.koi.core.data.dlna

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CastMediaTest {

    @Test
    fun `只要 http 和 https 地址`() {
        assertEquals("http://192.168.1.5:8080/a.mp4", CastUrl.normalize(" http://192.168.1.5:8080/a.mp4\n"))
        assertEquals(
            "https://v.example.com/a.m3u8?t=1&s=%2F",
            CastUrl.normalize("HTTPS://v.example.com/a.m3u8?t=1&s=%2F"),
        )
        assertEquals("http://[fe80::1]:80/a", CastUrl.normalize("http://[fe80::1]:80/a"))
        listOf(
            "", "a.mp4", "/sdcard/a.mp4", "file:///sdcard/a.mp4", "content://media/1", "data:video/mp4;base64,AA",
            "asset:///a", "rtsp://a/b",
            "ftp://a/b", "javascript:alert(1)", "http:/a/b", "http://", "http:///a", "http://:80/a",
            "http://a\r\nX: 1/b",
            "http://a b/c", "http://a\\@b/c", "http://例子/a", "http://a/" + "x".repeat(10_000),
        ).forEach { assertNull(it, CastUrl.normalize(it)) }
    }

    @Test
    fun `指向电视自己的不要`() {
        listOf(
            "http://localhost/a", "http://LOCALHOST:8790/a", "http://localhost./a", "http://127.0.0.1:49790/a",
            "http://127.1/a",
            "http://0.0.0.0/a", "http://user@127.0.0.1/a", "http://[::1]/a", "http://[::]/a",
            "http://[::ffff:127.0.0.1]/a",
        ).forEach { assertNull(it, CastUrl.normalize(it)) }
        assertEquals("http://localhost.example.com/a", CastUrl.normalize("http://localhost.example.com/a"))
    }

    @Test
    fun `没转义的空格和中文替它转义，转义过的不动`() {
        assertEquals("http://a/%E7%89%87%20%5B1%5D.mkv", CastUrl.normalize("http://a/片%20%5B1%5D.mkv"))
        assertEquals("http://a/a%20b%7C.mp4?q=%F0%9F%98%80", CastUrl.normalize("http://a/a b|.mp4?q=😀"))
    }

    @Test
    fun `读 DIDL-Lite 里的标题、类型和时长`() {
        val didl = DidlLite.parse(
            """<DIDL-Lite xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/" xmlns:dc="http://purl.org/dc/elements/1.1/"
            xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/"><item id="1" parentID="0" restricted="1">
            <dc:title>第 1 集 &amp;
 开端</dc:title><upnp:class>object.item.videoItem</upnp:class>
            <res protocolInfo="http-get:*:image/jpeg:*">http://a/poster.jpg</res>
            <res duration="0:24:10.000" protocolInfo="http-get:*:Video/X-Matroska:DLNA.ORG_OP=01">http://a/1.mkv</res>
            </item></DIDL-Lite>""",
            "http://a/1.mkv",
        )
        assertEquals("第 1 集 &  开端", didl.title)
        assertEquals("video/x-matroska", didl.mimeType)
        assertEquals(1_450_000L, didl.durationMillis)
        assertFalse(didl.isImage)
    }

    @Test
    fun `没有说明、说明写坏了、缺一部分都行`() {
        listOf("", "  ", "不是 XML", "<DIDL-Lite><item>", "<DIDL-Lite/>").forEach {
            val didl = DidlLite.parse(it, "http://a/1.mp4")
            assertNull(didl.title)
            assertNull(didl.mimeType)
            assertNull(didl.durationMillis)
            assertFalse(didl.isImage)
        }
        val wildcard =
            DidlLite.parse(
                "<DIDL-Lite><item><title> </title><res protocolInfo=\"http-get:*:*:*\" duration=\"0:00:00\"/></item>" +
                    "</DIDL-Lite>",
                "x",
            )
        assertNull(wildcard.title)
        assertNull(wildcard.mimeType)
        assertNull(wildcard.durationMillis)
    }

    @Test
    fun `太长的标题截断`() {
        assertEquals(200, DidlLite.parse("<D><item><title>${"长".repeat(5000)}</title></item></D>", "x").title?.length)
    }

    @Test
    fun `认得出图片`() {
        assertTrue(DidlLite.parse("<D><item><class>object.item.imageItem.photo</class></item></D>", "x").isImage)
        assertTrue(
            DidlLite.parse("<D><item><res protocolInfo=\"http-get:*:image/png:*\">x</res></item></D>", "x").isImage,
        )
    }
}
