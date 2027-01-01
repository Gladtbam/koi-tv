package io.github.gladtbam.koi.core.data.screenshots

import io.github.gladtbam.koi.core.data.lan.PageLanguage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ScreenshotsTest {

    @get:Rule
    val folder = TemporaryFolder()

    /** 2026-12-24 前后，按秒走。 */
    private var now = 1_798_100_000_000L
    private var free = Long.MAX_VALUE
    private val dir by lazy { File(folder.root, "screenshots") }
    private val screenshots by lazy { Screenshots(dir, now = { now }, freeBytes = { free }) }

    private suspend fun save(bytes: Int = 10): Boolean = screenshots.save { it.write(ByteArray(bytes)) }

    @Test
    fun `新的在前面，同一秒里截的不会互相覆盖`() = runTest {
        assertTrue(save())
        assertTrue(save())
        now += 1_000
        save()
        val names = screenshots.list().map { it.name }
        assertEquals(3, names.toSet().size)
        assertTrue(names.all { Regex("""Koi-\d{8}-\d{6}(-\d+)?\.jpg""").matches(it) })
        assertEquals(names.max(), names.first())
        assertEquals(3, screenshots.count.value)
        assertEquals(30L, screenshots.sizeBytes())
    }

    @Test
    fun `只留最近的几张`() = runTest {
        repeat(Screenshots.MAX_COUNT + 5) {
            save()
            now += 1_000
        }
        assertEquals(Screenshots.MAX_COUNT, screenshots.count.value)
        assertEquals(now - 1_000, screenshots.list().first().lastModified())
    }

    @Test
    fun `在电视上看时新的在前面，放了太久的不列，可以单独删一张`() = runTest {
        save()
        now += Screenshots.MAX_AGE_MILLIS
        save()
        now += 1_000
        save()
        val shots = screenshots.all()
        assertEquals(listOf(now, now - 1_000), shots.map { it.takenAtMillis })

        screenshots.delete(shots.first())
        assertEquals(shots.drop(1), screenshots.all())
        assertEquals(1, screenshots.count.value)
        // 已经不在了的再删一次也没事
        screenshots.delete(shots.first())
        assertEquals(1, screenshots.count.value)
    }

    @Test
    fun `总大小有上限，刚截的那张再大也留着`() = runTest {
        save()
        now += 1_000
        assertTrue(save(bytes = (Screenshots.MAX_TOTAL_BYTES + 1).toInt()))
        assertEquals(1, screenshots.count.value)
        assertEquals(now, screenshots.list().single().lastModified())
    }

    @Test
    fun `放久了的删掉`() = runTest {
        save()
        now += Screenshots.MAX_AGE_MILLIS - 1_000
        save()
        now += 2_000
        screenshots.removeOld()
        assertEquals(1, screenshots.count.value)
    }

    @Test
    fun `写到一半出错、存储空间不够时不留半张`() = runTest {
        assertFalse(screenshots.save { throw IOException("写不进去") })
        free = 0
        assertFalse(save())
        assertEquals(0, screenshots.count.value)
        assertEquals(emptyList<String>(), dir.list().orEmpty().toList())
    }

    @Test
    fun `全部清除`() = runTest {
        save()
        screenshots.clear()
        assertEquals(0, screenshots.count.value)
        assertEquals(0L, screenshots.sizeBytes())
    }

    // ---- 网页 ----

    private val server by lazy { ScreenshotServer(screenshots, File(folder.root, "server")) }

    private fun get(path: String): String {
        val out = ByteArrayOutputStream()
        server.handle(
            ByteArrayInputStream(
                "GET $path HTTP/1.1\r\nHost: 192.168.1.20:8790\r\nAccept-Language: zh-CN\r\n\r\n".toByteArray(),
            ),
            out,
        )
        return out.toString(Charsets.ISO_8859_1.name())
    }

    @Test
    fun `网页列出每一张，能取到图片`() = runTest {
        assertFalse(get("/").contains("<img"))
        screenshots.save { it.write("图片".toByteArray()) }
        val name = screenshots.list().single().name
        assertTrue(get("/").contains("""<img src="/$name""""))
        val image = get("/$name")
        assertTrue(image.startsWith("HTTP/1.1 200"))
        assertTrue(image.contains("Content-Type: image/jpeg"))
        assertTrue(image.contains("Content-Length: 6"))
        assertTrue(image.endsWith(String("图片".toByteArray(), Charsets.ISO_8859_1)))
    }

    @Test
    fun `只给列出来的，读不到别的文件`() = runTest {
        save()
        File(folder.root, "secret.jpg").writeText("x")
        File(dir, "saving.tmp").writeText("x")
        listOf("/../secret.jpg", "/..%2Fsecret.jpg", "/saving.tmp", "/没有.jpg").forEach {
            assertTrue(it, get(it).startsWith("HTTP/1.1 404"))
        }
    }

    @Test
    fun `三种语言的说明都有`() {
        PageLanguage.entries.forEach { lang ->
            assertTrue(ScreenshotPage.list(lang, emptyList()).contains("<html lang=\"${lang.htmlLang}\">"))
        }
    }
}
