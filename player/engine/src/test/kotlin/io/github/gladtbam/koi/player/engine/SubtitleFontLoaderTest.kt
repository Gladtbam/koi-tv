package io.github.gladtbam.koi.player.engine

import androidx.media3.common.C
import androidx.media3.common.DataReader
import io.github.gladtbam.koi.core.model.FontAttachment
import java.io.IOException
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SubtitleFontLoaderTest {

    private val added: MutableList<String> = Collections.synchronizedList(mutableListOf())
    private val playbackFonts = PlaybackFonts({ name, _ -> added += name }, maxKeptBytes = 100)

    private fun font(name: String) = FontAttachment(url = "https://server/$name", fileName = name)

    @Test
    fun `上一个播放器交过的字体直接用，只下载缺的`() {
        val carried = PlaybackFonts({ _, _ -> }, maxKeptBytes = 100).apply {
            add("a.ttf", ByteArray(3))
            add("b.ttf", ByteArray(4))
        }.snapshot()
        val downloaded = Collections.synchronizedList(mutableListOf<String>())
        val loader =
            SubtitleFontLoader(listOf(font("a.ttf"), font("b.ttf"), font("c.ttf")), carried, playbackFonts, HEAP) {
                    url,
                    _,
                ->
                downloaded += url
                ByteArray(5)
            }

        loader.start()

        assertTrue(loader.awaitLoaded(5_000))
        assertEquals(listOf("https://server/c.ttf"), downloaded)
        assertEquals(setOf("a.ttf", "b.ttf", "c.ttf"), added.toSet())
        // 新播放器也留下了，再换一次还能用
        assertEquals(listOf("a.ttf", "b.ttf", "c.ttf"), playbackFonts.snapshot().map { it.fileName }.sorted())
    }

    @Test
    fun `都有了就不用等`() {
        val carried = PlaybackFonts({ _, _ -> }, maxKeptBytes = 100).apply { add("a.ttf", ByteArray(3)) }.snapshot()
        val loader = SubtitleFontLoader(listOf(font("a.ttf")), carried, playbackFonts, HEAP) { _, _ -> error("不该下载") }

        loader.start()

        assertTrue(loader.awaitLoaded(5_000))
        assertEquals(listOf("a.ttf"), added)
    }

    @Test
    fun `几个字体一起下载`() {
        val running = AtomicInteger()
        val most = AtomicInteger()
        val allStarted = CountDownLatch(SubtitleFontLoader.MAX_PARALLEL_DOWNLOADS)
        val fonts = (1..6).map { font("$it.ttf") }
        val loader = SubtitleFontLoader(fonts, emptyList(), playbackFonts, HEAP) { _, _ ->
            most.accumulateAndGet(running.incrementAndGet(), ::maxOf)
            allStarted.countDown()
            allStarted.await(5, TimeUnit.SECONDS)
            running.decrementAndGet()
            ByteArray(1)
        }

        loader.start()

        assertTrue(loader.awaitLoaded(5_000))
        assertEquals(SubtitleFontLoader.MAX_PARALLEL_DOWNLOADS, most.get())
        assertEquals(6, added.size)
    }

    @Test
    fun `下载失败的跳过，其余照样交给 libass`() {
        val loader =
            SubtitleFontLoader(listOf(font("bad.ttf"), font("good.ttf")), emptyList(), playbackFonts, HEAP) { url, _ ->
                if (url.endsWith("bad.ttf")) throw IOException("404")
                ByteArray(2)
            }

        loader.start()

        assertTrue(loader.awaitLoaded(5_000))
        assertEquals(listOf("good.ttf"), added)
    }

    @Test
    fun `已经有的先交给 libass，等不到的到了再交，过了时间不再等`() {
        val release = CountDownLatch(1)
        val carried = PlaybackFonts({ _, _ -> }, maxKeptBytes = 100).apply { add("a.ttf", ByteArray(3)) }.snapshot()
        val loader =
            SubtitleFontLoader(listOf(font("a.ttf"), font("slow.ttf")), carried, playbackFonts, HEAP) { _, _ ->
                release.await(5, TimeUnit.SECONDS)
                ByteArray(1)
            }

        loader.start()
        assertFalse(loader.awaitLoaded(200))
        assertEquals(listOf("a.ttf"), added)

        release.countDown()
        // 已经等过一次（超时了）：换一条外挂字幕再来等时不再等，之后到的字体直接交给 libass
        val again = System.nanoTime()
        loader.awaitLoaded(5_000)
        assertTrue(System.nanoTime() - again < TimeUnit.SECONDS.toNanos(1))
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (added.size < 2 && System.nanoTime() < deadline) Thread.sleep(10)
        assertEquals(listOf("a.ttf", "slow.ttf"), added)
    }

    @Test
    fun `等的时候中断了重新来、几条字幕一起等，都等到字体来了为止`() {
        val release = CountDownLatch(1)
        val loader = SubtitleFontLoader(listOf(font("slow.ttf")), emptyList(), playbackFonts, HEAP) { _, _ ->
            release.await(5, TimeUnit.SECONDS)
            ByteArray(1)
        }
        loader.start()
        // 快进时 Media3 中断正在读字幕的线程
        val seeking = Thread { runCatching { loader.awaitLoaded(5_000) } }.apply { start() }
        Thread.sleep(50)
        seeking.interrupt()
        seeking.join()

        val results = Collections.synchronizedList(mutableListOf<Boolean>())
        val subtitles = List(2) { Thread { results += loader.awaitLoaded(5_000) }.apply { start() } }
        Thread.sleep(50)
        assertEquals(emptyList<Boolean>(), results)
        release.countDown()
        subtitles.forEach { it.join(5_000) }
        assertEquals(listOf(true, true), results)
        assertEquals(listOf("slow.ttf"), added)
    }

    @Test
    fun `换播放器时马上停下，不占着内存等`() {
        val stopped = CountDownLatch(3)
        val loader = SubtitleFontLoader(
            (1..6).map { font("$it.ttf") },
            emptyList(),
            playbackFonts,
            heapBytes = 10 * 1024,
        ) { _, reserve ->
            try {
                // 一个在下载，另外两个在等地方
                reserve(10 * 1024)
                Thread.sleep(60_000)
                ByteArray(1)
            } finally {
                stopped.countDown()
            }
        }
        loader.start()
        Thread.sleep(50)
        loader.cancel()
        assertTrue(stopped.await(5, TimeUnit.SECONDS))
        assertTrue(loader.awaitLoaded(5_000))
        assertEquals(emptyList<String>(), added)
    }

    @Test
    fun `正在等服务器回应的收不到中断，换播放器时断开它`() {
        val started = CountDownLatch(1)
        val disconnected = CountDownLatch(1)
        val stopped = CountDownLatch(1)
        val waiting = object : SubtitleFontLoader.FontDownload {
            override fun download(url: String, reserve: (bytes: Int?) -> Unit): ByteArray {
                started.countDown()
                while (disconnected.count > 0) runCatching { disconnected.await(5, TimeUnit.SECONDS) }
                stopped.countDown()
                throw IOException("断开了")
            }

            override fun cancel() = disconnected.countDown()
        }
        val loader = SubtitleFontLoader(listOf(font("a.ttf")), emptyList(), playbackFonts, HEAP, waiting)
        loader.start()
        started.await(5, TimeUnit.SECONDS)
        loader.cancel()
        assertTrue(stopped.await(5, TimeUnit.SECONDS))
    }

    @Test
    fun `上一个播放器留下的还没交完又换播放器，也不会丢`() {
        val handing = CountDownLatch(1)
        val release = CountDownLatch(1)
        val slow = PlaybackFonts(
            { _, _ ->
                handing.countDown()
                runCatching { release.await(5, TimeUnit.SECONDS) }
            },
            maxKeptBytes = 100,
        )
        val carried = listOf(LoadedFont("a.ttf", ByteArray(3)), LoadedFont("b.ttf", ByteArray(4)))
        val loader = SubtitleFontLoader(listOf(font("a.ttf"), font("b.ttf")), carried, slow, HEAP) { _, _ ->
            error("不该下载")
        }
        loader.start()
        handing.await(5, TimeUnit.SECONDS)
        loader.cancel()
        release.countDown()
        assertEquals(listOf("a.ttf", "b.ttf"), slow.snapshot().map { it.fileName })
    }

    @Test
    fun `同时在内存里的字体不超过上限，自己就放不下的跳过`() {
        val sizes = mapOf("a" to 6, "b" to 6, "c" to 3, "big" to 11, "d" to 10, "e" to 1).mapValues { it.value * 1024 }
        val held = AtomicInteger()
        val most = AtomicInteger()
        val fonts = PlaybackFonts(
            { name, bytes ->
                // 交给 libass 之前都占着
                Thread.sleep(20)
                held.addAndGet(-bytes.size)
                added += name
            },
            maxKeptBytes = 0,
        )
        val loader = SubtitleFontLoader(
            sizes.keys.map(::font),
            emptyList(),
            fonts,
            heapBytes = 10 * 1024,
        ) { url, reserve ->
            val size = sizes.getValue(url.substringAfterLast('/'))
            // 有的服务器不说有多大
            reserve(size.takeIf { url.last() != 'e' })
            most.accumulateAndGet(held.addAndGet(size), ::maxOf)
            Thread.sleep(20)
            ByteArray(size)
        }

        loader.start()

        assertTrue(loader.awaitLoaded(5_000))
        assertEquals(setOf("a", "b", "c", "d", "e"), added.toSet())
        assertTrue("最多 ${most.get()}", most.get() <= 10 * 1024)
    }

    @Test
    fun `没有字体时马上完成`() {
        val loader = SubtitleFontLoader(emptyList(), emptyList(), playbackFonts, HEAP) { _, _ -> error("不该下载") }

        loader.start()

        assertTrue(loader.awaitLoaded(0))
    }

    @Test
    fun `同一个字体只交一次，留下的有上限`() {
        val fonts = PlaybackFonts({ name, _ -> added += name }, maxKeptBytes = 10)

        fonts.add("a.ttf", ByteArray(6))
        // 回到文件开头，又读到一遍
        fonts.add("a.ttf", ByteArray(6))
        fonts.add("b.ttf", ByteArray(6))
        fonts.add("c.ttf", ByteArray(4))
        // 名字一样、内容不同的是另一个
        fonts.add("a.ttf", ByteArray(6) { 1 })

        assertEquals(listOf("a.ttf", "b.ttf", "c.ttf", "a.ttf"), added)
        // b 放不下，没留；c 还放得下
        assertEquals(listOf("a.ttf", "c.ttf"), fonts.snapshot().map { it.fileName })
    }

    @Test
    fun `字体太大时读到上限就停，不全放进内存`() {
        class Endless(private val size: Int) : DataReader {
            var given = 0

            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                if (given >= size) return C.RESULT_END_OF_INPUT
                return minOf(length, size - given).also { given += it }
            }
        }
        assertEquals(200_000, SubtitleFontLoader.readAtMost(Endless(200_000), limit = 200_000).size)
        assertEquals(150_000, SubtitleFontLoader.readAtMost(Endless(200_000), limit = 200_000, length = 150_000).size)
        assertThrows(IOException::class.java) {
            SubtitleFontLoader.readAtMost(Endless(1_000), limit = 200_000, length = 1_001)
        }
        val huge = Endless(100_000_000)
        assertThrows(IOException::class.java) { SubtitleFontLoader.readAtMost(huge, limit = 200_000) }
        assertTrue(huge.given < 300_000)
    }

    @Test
    fun `应用能用的内存越少，给换播放器留的字体越少`() {
        val mib = 1024L * 1024
        assertEquals(4 * mib, PlaybackFonts.maxKeptBytes(memoryClass = 48))
        assertEquals(16 * mib, PlaybackFonts.maxKeptBytes(memoryClass = 96))
        assertEquals(32 * mib, PlaybackFonts.maxKeptBytes(memoryClass = 192))
        assertEquals(32 * mib, PlaybackFonts.maxKeptBytes(memoryClass = 512))
    }

    private companion object {
        const val HEAP = 1024 * 1024
    }
}
