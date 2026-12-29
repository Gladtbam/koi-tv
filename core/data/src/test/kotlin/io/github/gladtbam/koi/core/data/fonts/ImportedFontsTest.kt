package io.github.gladtbam.koi.core.data.fonts

import java.io.File
import java.nio.charset.Charset
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ImportedFontsTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val fontDir by lazy { File(folder.root, "fonts") }
    private val store by lazy { ImportedFonts(fontDir, File(folder.root, ".staging")) }

    private fun upload(bytes: ByteArray): File = folder.newFile().apply { writeBytes(bytes) }

    private fun zip(charset: Charset, vararg entries: Pair<String, ByteArray>): File {
        val file = folder.newFile()
        ZipOutputStream(file.outputStream(), charset).use { zip ->
            entries.forEach { (name, bytes) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return file
    }

    @Test
    fun `导入字体文件，按字体名列出`() {
        val report = store.import("C:\\Users\\me\\Desktop\\FZLTH.ttf", upload(testFont("FZLanTingHei")))
        assertEquals(listOf("FZLTH.ttf"), report.imported.map { it.fileName })
        assertEquals(emptyList<RejectedFont>(), report.rejected)
        store.import("a.otf", upload(testFont("Aardvark")))
        assertEquals(listOf("Aardvark", "FZLanTingHei"), store.fonts.value!!.map { it.faces.first().family })
        // 只是文件名相同、字体不同时两个都留着
        store.import("a.otf", upload(testFont("Abacus")))
        assertEquals(listOf("Aardvark", "Abacus", "FZLanTingHei"), store.fonts.value!!.map { it.faces.first().family })
        // 同一个字体再传一次时替换掉，不多出一份
        store.import("a.otf", upload(testFont("Abacus")))
        store.import("a.otf", upload(testFont("Aardvark")))
        assertEquals(setOf("a.otf", "a (2).otf", "FZLTH.ttf"), store.fonts.value!!.map { it.fileName }.toSet())
        // 临时文件都清理掉了
        assertEquals(emptyList<String>(), File(folder.root, ".staging").list()!!.toList())
    }

    @Test
    fun `不是字体、网页字体格式、扩展名不对但确实是字体`() {
        assertEquals(
            listOf(RejectedFont("readme.ttf", FontRejection.NOT_A_FONT)),
            store.import("readme.ttf", upload("hello".toByteArray())).rejected,
        )
        assertEquals(
            listOf(RejectedFont("web.woff2", FontRejection.UNSUPPORTED_FORMAT)),
            store.import("web.woff2", upload(testFont("Web"))).rejected,
        )
        assertEquals(
            listOf(RejectedFont("notes.txt", FontRejection.NOT_A_FONT)),
            store.import("notes.txt", upload("hello".toByteArray())).rejected,
        )
        assertEquals(
            listOf("noext"),
            store.import("noext", upload(testFont("No Extension"))).imported.map { it.fileName },
        )
    }

    @Test
    fun `解出来的内容太多时后面的不再解`() {
        val padded = testFont("A") + ByteArray(3_000)
        val file =
            zip(
                Charsets.UTF_8,
                "a.ttf" to padded,
                "x/b.ttf" to testFont("B") + ByteArray(3_000),
                "c.ttf" to testFont("C"),
                "d.ttf" to testFont("D"),
            )
        val small = ImportedFonts(fontDir, File(folder.root, ".staging"), maxZipBytes = 4_000)
        val report = small.import("pack.zip", file)
        assertEquals(listOf("a.ttf", "b.ttf"), report.imported.map { it.fileName })
        assertEquals(listOf(RejectedFont("pack.zip", FontRejection.TOO_LARGE)), report.rejected)
    }

    @Test
    fun `压缩包里不是字体的内容也算进解出来的大小`() {
        val file = zip(Charsets.UTF_8, "a.ttf" to testFont("A"), "说明.txt" to ByteArray(9_000), "b.ttf" to testFont("B"))
        val report = ImportedFonts(fontDir, File(folder.root, ".staging"), maxZipBytes = 4_000).import("pack.zip", file)
        assertEquals(listOf("a.ttf"), report.imported.map { it.fileName })
        assertEquals(listOf(RejectedFont("pack.zip", FontRejection.TOO_LARGE)), report.rejected)
    }

    @Test
    fun `zip 字体包只取字体，GBK 编码的文件名也能读`() {
        val gbk = Charset.forName("GBK")
        val file = zip(
            gbk,
            "字体/方正兰亭黑.TTF" to testFont("FZLanTingHei"),
            "字体/说明.txt" to "readme".toByteArray(),
            "__MACOSX/字体/._方正兰亭黑.TTF" to ByteArray(10),
            "字体/web.woff" to ByteArray(10),
            "字体/坏的.otf" to "broken".toByteArray(),
        )
        val report = store.import("字体包.zip", file)
        assertEquals(listOf("方正兰亭黑.TTF"), report.imported.map { it.fileName })
        assertEquals(
            listOf(
                RejectedFont("web.woff", FontRejection.UNSUPPORTED_FORMAT),
                RejectedFont("坏的.otf", FontRejection.NOT_A_FONT),
            ),
            report.rejected,
        )
        assertTrue(File(fontDir, "方正兰亭黑.TTF").exists())
    }

    @Test
    fun `没有字体的压缩包`() {
        val file = zip(Charsets.UTF_8, "readme.txt" to "hi".toByteArray())
        assertEquals(
            listOf(RejectedFont("pack.zip", FontRejection.NOT_A_FONT)),
            store.import("pack.zip", file).rejected,
        )
    }

    @Test
    fun `删除`() {
        store.import("a.ttf", upload(testFont("A")))
        assertTrue(store.delete("a.ttf"))
        assertFalse(store.delete("../a.ttf"))
        assertEquals(emptyList<LocalFont>(), store.fonts.value)
    }

    @Test
    fun `全部删除`() {
        store.import("a.ttf", upload(testFont("A")))
        store.import("b.ttf", upload(testFont("B")))
        store.clear()
        assertEquals(emptyList<LocalFont>(), store.fonts.value)
        assertEquals(0, fontDir.list()!!.size)
    }

    @Test
    fun `存成文件时的名字`() {
        assertEquals("a_b.ttf", ImportedFonts.safeFileName("a:b.ttf"))
        assertEquals("_.hidden.ttf", ImportedFonts.safeFileName(".hidden.ttf"))
        assertEquals("x.ttf", ImportedFonts.safeFileName("dir/x.ttf"))
        assertEquals(120 + 4, ImportedFonts.safeFileName("a".repeat(300) + ".ttf").length)
    }
}
