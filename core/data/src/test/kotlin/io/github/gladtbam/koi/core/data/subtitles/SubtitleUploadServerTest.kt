package io.github.gladtbam.koi.core.data.subtitles

import io.github.gladtbam.koi.core.data.lan.PageLanguage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SubtitleUploadServerTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val item = SubtitleItem("server", "e1")
    private val store by lazy { LocalSubtitles(File(folder.root, "subtitles"), io = EmptyCoroutineContext) }
    private val server by lazy { SubtitleUploadServer(store, File(folder.root, "upload")) }

    private fun request(raw: ByteArray): String {
        val out = ByteArrayOutputStream()
        server.handle(ByteArrayInputStream(raw), out)
        return out.toString(Charsets.UTF_8.name())
    }

    private fun get() =
        request("GET / HTTP/1.1\r\nHost: 192.168.1.20:8790\r\nAccept-Language: zh-CN\r\n\r\n".toByteArray())

    private fun upload(vararg files: Pair<String, String>): String {
        val body = files.joinToString("") { (name, text) ->
            "--b\r\nContent-Disposition: form-data; name=\"subtitles\"; filename=\"$name\"\r\n\r\n$text\r\n"
        } + "--b--\r\n"
        val bytes = body.toByteArray()
        val head = "POST /upload HTTP/1.1\r\nHost: 192.168.1.20:8790\r\nAccept-Language: zh-CN\r\n" +
            "Content-Type: multipart/form-data; boundary=b\r\nContent-Length: ${bytes.size}\r\n\r\n"
        return request(head.toByteArray() + bytes)
    }

    private val srt = "1\n00:00:01,000 --> 00:00:03,500\n你好\n"

    @Test
    fun `没有在播的一集时什么都不给`() {
        assertTrue(get().startsWith("HTTP/1.1 404"))
        assertTrue(upload("a.srt" to srt).startsWith("HTTP/1.1 404"))
    }

    @Test
    fun `网页上写着加给哪一集，传来的存到这一集并通知播放页`() = runTest {
        server.target = SubtitleUploadServer.Target(item, "某部剧 S01E01 <第一集>")
        assertTrue(get().contains("某部剧 S01E01 &lt;第一集&gt;"))

        val uploads = mutableListOf<SubtitleUpload>()
        val job = CoroutineScope(Dispatchers.Unconfined).launch { server.uploads.toList(uploads) }
        val page = upload("某部剧 01.srt" to srt, "说明.txt" to "你好")
        job.cancel()

        assertTrue(page.startsWith("HTTP/1.1 200"))
        assertTrue(page.contains("<li>某部剧 01</li>"))
        assertTrue(page.contains("说明.txt：不是支持的字幕文件"))
        val upload = uploads.single()
        assertEquals(item, upload.item)
        assertEquals(store.load(item).files, upload.added)
        assertEquals(listOf(SubtitleRejection.NOT_A_SUBTITLE), upload.rejected.map { it.reason })
        assertTrue(get().contains("<li>某部剧 01</li>"))
    }

    @Test
    fun `没选文件就提交`() {
        server.target = SubtitleUploadServer.Target(item, "某部电影")
        // 浏览器这时发来的是一个没有名字的空文件
        assertTrue(upload("" to "").contains("未收到文件"))
    }

    @Test
    fun `三种语言的说明都有`() {
        PageLanguage.entries.forEach { lang ->
            assertTrue(SubtitleUploadPage.form(lang, "某部电影", emptyList()).contains("<html lang=\"${lang.htmlLang}\">"))
        }
    }
}
