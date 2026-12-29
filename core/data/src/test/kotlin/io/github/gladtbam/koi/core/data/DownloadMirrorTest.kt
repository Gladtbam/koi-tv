package io.github.gladtbam.koi.core.data

import java.io.ByteArrayInputStream
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DownloadMirrorTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val url = "https://github.com/o/r/releases/download/v1/a.apk"
    private var mirror: String? = "https://gh.example.com"
    private val requested = mutableListOf<String>()
    private var clock = 0L
    private val requests = MirroredRequests({ mirror }, { _, _ -> }, { clock })

    private fun run(failing: (String) -> Boolean, address: String = url): String =
        requests.run(address) { target, viaMirror ->
            requested += target
            assertEquals(target != address, viaMirror)
            if (failing(target)) throw IOException("连不上")
            target
        }

    @Test
    fun `整理填的镜像地址`() {
        assertEquals("https://gh.example.com", normalizeMirrorAddress(" gh.example.com/ "))
        assertEquals("https://gh.example.com", normalizeMirrorAddress("HTTPS://gh.example.com"))
        assertEquals("http://192.168.1.10:8080/proxy", normalizeMirrorAddress("http://192.168.1.10:8080/proxy//"))
        assertEquals("https://gh.example.com", normalizeMirrorAddress("https://gh.example.com/https://github.com/"))
        for (text in listOf(
            "",
            "  ",
            "https://",
            "ftp://gh.example.com",
            "gh example",
            "https://a:b@gh.example.com",
            "https://gh.example.com/?u=",
            ":8080",
        )) {
            assertNull(text, normalizeMirrorAddress(text))
        }
    }

    @Test
    fun `直接连得上时不经过镜像`() {
        assertEquals(url, run(failing = { false }))
        assertEquals(listOf(url), requested)
    }

    @Test
    fun `没填镜像时只直接连`() {
        mirror = null
        assertThrows(IOException::class.java) { run(failing = { true }) }
        assertEquals(listOf(url), requested)
    }

    @Test
    fun `直接连不上时经过镜像，之后同一个域名先走镜像`() {
        val blocked = { target: String -> target.startsWith("https://github.com") }
        val mirrored = "https://gh.example.com/$url"
        assertEquals(mirrored, run(blocked))
        assertEquals(mirrored, run(blocked))
        assertEquals(listOf(url, mirrored, mirrored), requested)
        // 别的域名照样先直接连
        val api = "https://api.github.com/repos/o/r"
        assertEquals(api, run(blocked, api))
        // 镜像后来坏了，直接连又可以了
        assertEquals(url, run(failing = { it.startsWith("https://gh.") }))
        requested.clear()
        assertEquals(url, run(failing = { false }))
        assertEquals(listOf(url), requested)
    }

    @Test
    fun `两条路都不行时报错`() {
        assertThrows(IOException::class.java) { run(failing = { true }) }
        assertEquals(2, requested.size)
        // 没有因此认定要先走镜像
        requested.clear()
        run(failing = { false })
        assertEquals(listOf(url), requested)
    }

    private val content = ByteArray(300_000) { (it % 251).toByte() }
    private val sha256 = MessageDigest.getInstance("SHA-256").digest(content).joinToString("") { "%02x".format(it) }

    /** 每读一次过 [millis] 毫秒，最多给 1000 字节。 */
    private fun slowly(millis: Long): InputStream = object : FilterInputStream(ByteArrayInputStream(content)) {
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            clock += millis
            return super.read(b, off, minOf(len, 1_000))
        }
    }

    private suspend fun download(target: File, open: (String) -> InputStream): DownloadCheck = requests.download(url, {
        requested += it
        open(it)
    }, target, content.size.toLong(), sha256) {}

    @Test
    fun `直接下载太慢时换成镜像从头下`() = runTest {
        val target = File(folder.root, "a.apk")
        val check = download(target) { if (it == url) slowly(500) else ByteArrayInputStream(content) }
        assertEquals(DownloadCheck.OK, check)
        assertEquals(listOf(url, "https://gh.example.com/$url"), requested)
        assertTrue(target.readBytes().contentEquals(content))
    }

    @Test
    fun `直接下载慢、镜像也不行时，再直接下完`() = runTest {
        val mirrored = "https://gh.example.com/$url"
        val open = { address: String -> if (address == url) slowly(500) else throw IOException("镜像停了") }
        assertEquals(DownloadCheck.OK, download(File(folder.root, "a.apk"), open))
        assertEquals(listOf(url, mirrored, url), requested)
    }

    @Test
    fun `镜像给的是网页时算它不行，直接连得上以后不再先走它`() = runTest {
        val page = "<html>".toByteArray()
        var offline = true
        val open = { address: String ->
            when {
                address != url -> ByteArrayInputStream(page)
                offline -> throw IOException("连不上")
                else -> ByteArrayInputStream(content)
            }
        }
        val target = File(folder.root, "a.apk")
        assertTrue(runCatching { download(target, open) }.exceptionOrNull() is IOException)

        offline = false
        requested.clear()
        assertEquals(DownloadCheck.OK, download(target, open))
        assertEquals(listOf(url), requested)
    }

    @Test
    fun `没填镜像，或者已经走了镜像时，慢也下完`() = runTest {
        mirror = null
        assertEquals(DownloadCheck.OK, download(File(folder.root, "a.apk")) { slowly(500) })
        mirror = "https://gh.example.com"
        val check = download(File(folder.root, "b.apk")) { if (it == url) throw IOException("连不上") else slowly(500) }
        assertEquals(DownloadCheck.OK, check)
    }

    @Test
    fun `开头不慢，后面慢下来的接着下`() = runTest {
        val big = ByteArray(2_300_000) { (it % 251).toByte() }
        val sha = MessageDigest.getInstance("SHA-256").digest(big).joinToString("") { "%02x".format(it) }
        var reads = 0
        val open = { address: String ->
            requested += address
            object : FilterInputStream(ByteArrayInputStream(big)) {
                // 前 15 秒每秒 131 KB，之后每次都等一分钟
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    clock += if (reads++ < 31) 500 else 60_000
                    return super.read(b, off, minOf(len, 65_536))
                }
            }
        }
        assertEquals(
            DownloadCheck.OK,
            requests.download(url, open, File(folder.root, "a.apk"), big.size.toLong(), sha) {},
        )
        assertEquals(listOf(url), requested)
    }
}
