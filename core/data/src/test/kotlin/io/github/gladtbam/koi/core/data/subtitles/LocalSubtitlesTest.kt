package io.github.gladtbam.koi.core.data.subtitles

import io.github.gladtbam.koi.core.model.MediaVersion
import java.io.File
import java.nio.charset.Charset
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LocalSubtitlesTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val root by lazy { File(folder.root, "subtitles") }
    private var free = Long.MAX_VALUE
    private fun store() = LocalSubtitles(root, { free }, EmptyCoroutineContext)
    private val subtitles by lazy { store() }

    private val first = SubtitleItem("server", "e1")
    private val second = SubtitleItem("server", "e2")
    private val srt = "1\n00:00:01,000 --> 00:00:03,500\n你们怎么会在这里？\n"
    private val ass = "[Script Info]\nScriptType: v4.00+\n[V4+ Styles]\n[Events]\n"

    private fun file(bytes: ByteArray) = folder.newFile().apply { writeBytes(bytes) }
    private fun LocalSubtitles.add(item: SubtitleItem, name: String, bytes: ByteArray) =
        (import(item, name, file(bytes)) as SubtitleImport.Added).subtitle

    @Test
    fun `按集存，重新打开还在，新加的就是接下来要用的`() = runTest {
        subtitles.add(first, "某部剧 01.简体.srt", srt.toByteArray(Charset.forName("GBK")))
        val added = subtitles.add(first, "某部剧 01.ass", ass.toByteArray())

        val reopened = store().load(first)
        assertEquals(listOf("某部剧 01.简体" to "srt", "某部剧 01" to "ass"), reopened.files.map { it.name to it.format })
        assertEquals(added.id, reopened.selectedId)
        // 存下来的都是 UTF-8
        assertEquals(srt, reopened.files.first().file.readText())
        assertEquals(ItemSubtitles.EMPTY, store().load(second))
    }

    @Test
    fun `序号是负数，不和服务器的、只有播放器读到的重复`() = runTest {
        val a = subtitles.add(first, "a.srt", srt.toByteArray())
        val b = subtitles.add(first, "b.sup", "PG12345".toByteArray())
        assertNotEquals(a.trackIndex, b.trackIndex)
        assertTrue(LocalSubtitles.isLocal(a.trackIndex) && LocalSubtitles.isLocal(b.trackIndex))
        assertEquals(a.id, LocalSubtitles.idOf(a.trackIndex))
        listOf(0, 3, -1, -1000, -1002).forEach { assertFalse(LocalSubtitles.isLocal(it)) }

        val version = MediaVersion(
            id = "v", name = "", container = null, sizeBytes = null, bitrate = null, video = null,
            audioTracks = emptyList(),
            subtitleTracks = emptyList(), defaultAudioIndex = null, defaultSubtitleIndex = null,
        )
        val once = version.withLocalSubtitles(listOf(a, b))
        assertEquals(listOf("srt", "pgssub"), once.subtitleTracks.map { it.codec })
        assertEquals(listOf(a.trackIndex), once.withLocalSubtitles(listOf(a)).subtitleTracks.map { it.index })
    }

    @Test
    fun `删掉后再传同名的改好的，序号不一样；一样的文件传两次也不重复`() = runTest {
        val wrong = subtitles.add(first, "a.srt", srt.toByteArray())
        subtitles.delete(first, wrong.id)
        val fixed = subtitles.add(first, "a.srt", srt.replace("这里", "那里").toByteArray())
        assertNotEquals("按序号记下的时间不能用到新的上", wrong.id, fixed.id)
        val copies = (1..5).map { subtitles.add(first, "$it.srt", srt.toByteArray()).id }
        assertEquals(copies, copies.distinct())
    }

    @Test
    fun `内嵌字体很大的 ASS 只改了后面的时间，序号也不一样`() = runTest {
        fun withFonts(time: String) = (
            "[Script Info]\nScriptType: v4.00+\n\n[Fonts]\nfontname: a.ttf\n" + "!".repeat(600_000) +
                "\n\n[Events]\nFormat: Layer, Start, End, Style, Text\nDialogue: 0,$time,0:09:00.00,Default,字\n"
            ).toByteArray()
        val wrong = subtitles.add(first, "a.ass", withFonts("0:00:01.00"))
        subtitles.delete(first, wrong.id)
        assertNotEquals(wrong.id, subtitles.add(first, "a.ass", withFonts("0:00:06.00")).id)
    }

    @Test
    fun `同名的换成新的`() = runTest {
        subtitles.add(first, "a.srt", srt.toByteArray())
        val newer = subtitles.add(first, "a.srt", srt.replace("这里", "那里").toByteArray())
        val stored = subtitles.load(first)
        assertEquals(listOf(newer.id), stored.files.map { it.id })
        assertTrue(stored.files.single().file.readText().contains("那里"))
        assertTrue(subtitles.sizeBytes() > 0)
    }

    @Test
    fun `同名但格式不同的都留着`() = runTest {
        subtitles.add(first, "a.srt", srt.toByteArray())
        subtitles.add(first, "a.ass", "[Script Info]\nScriptType: v4.00+\n[V4+ Styles]\n".toByteArray())
        assertEquals(listOf("srt", "ass"), subtitles.load(first).files.map { it.format })
    }

    @Test
    fun `不是字幕的、太大的、空间不够时不收，也不留下东西`() = runTest {
        fun reason(name: String, bytes: ByteArray) =
            (subtitles.import(first, name, file(bytes)) as SubtitleImport.Rejected).reason
        assertEquals(SubtitleRejection.NOT_A_SUBTITLE, reason("小说.srt", "很久很久以前".toByteArray()))
        assertEquals(SubtitleRejection.NOT_A_SUBTITLE, reason("空.ass", ByteArray(0)))
        val large = folder.newFile()
        java.io.RandomAccessFile(large, "rw").use { it.setLength(LocalSubtitles.MAX_TEXT_BYTES + 1) }
        assertEquals(
            SubtitleRejection.TOO_LARGE,
            (subtitles.import(first, "a.ass", large) as SubtitleImport.Rejected).reason,
        )
        free = 1024
        assertEquals(SubtitleRejection.NO_SPACE, reason("a.srt", srt.toByteArray()))
        assertEquals(0, subtitles.sizeBytes())
        assertTrue(root.listFiles().orEmpty().isEmpty())
    }

    @Test(timeout = 30_000)
    fun `一集里的序号都用完时不再收，不会一直找下去`() {
        val folderName = subtitles.add(first, "0.srt", srt.toByteArray()).let { root.list()!!.single() }
        // 一条一条传太慢，直接写清单
        val used = (1..899).joinToString(",") { "{\"id\":$it,\"name\":\"第 $it 条\",\"format\":\"srt\"}" }
        val list = File(root, folderName).listFiles()!!.single { it.extension == "json" }
        list.writeText("{\"files\":[$used]}")
        val rejected = store().import(first, "新的.srt", file(srt.toByteArray()))
        assertEquals(SubtitleImport.Rejected("新的.srt", SubtitleRejection.FAILED), rejected)
        assertTrue(store().import(second, "新的.srt", file(srt.toByteArray())) is SubtitleImport.Added)
    }

    @Test
    fun `删除和选择`() = runTest {
        val a = subtitles.add(first, "a.srt", srt.toByteArray())
        val b = subtitles.add(first, "b.srt", srt.toByteArray())
        subtitles.select(first, a.id)
        assertEquals(a.id, subtitles.load(first).selectedId)
        subtitles.delete(first, a.id)
        assertEquals(listOf(b.id), subtitles.load(first).files.map { it.id })
        assertNull(subtitles.load(first).selectedId)
        assertFalse(a.file.exists())
        subtitles.delete(first, b.id)
        assertTrue(root.listFiles().orEmpty().isEmpty())
        // 没有传过字幕的集不会因为记选择留下文件
        subtitles.select(second, null)
        assertTrue(root.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun `全部删除`() = runTest {
        subtitles.add(first, "a.srt", srt.toByteArray())
        subtitles.add(second, "b.ass", ass.toByteArray())
        assertEquals((srt.toByteArray().size + ass.length).toLong(), subtitles.sizeBytes())
        subtitles.clear()
        assertEquals(ItemSubtitles.EMPTY, subtitles.load(first))
    }

    @Test
    fun `清单坏了当作没有`() = runTest {
        subtitles.add(first, "a.srt", srt.toByteArray())
        File(root.listFiles()!!.single(), "list.json").writeText("{坏的")
        assertEquals(ItemSubtitles.EMPTY, subtitles.load(first))
        subtitles.add(first, "b.srt", srt.toByteArray())
        assertEquals(listOf("b"), subtitles.load(first).files.map { it.name })
    }
}
