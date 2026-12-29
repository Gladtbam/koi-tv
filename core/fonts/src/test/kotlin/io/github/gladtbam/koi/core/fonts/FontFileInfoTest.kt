package io.github.gladtbam.koi.core.fonts

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FontFileInfoTest {

    @get:Rule
    val folder = TemporaryFolder()

    private fun write(bytes: ByteArray): File = folder.newFile().apply { writeBytes(bytes) }

    @Test
    fun `优先用中文名，有排版用的字体名时用它`() {
        val file = write(
            face(
                listOf(
                    win(0x0409, 1, "FZLanTingHei-B-GBK"),
                    win(0x0804, 1, "方正兰亭黑_GBK"),
                    win(0x0409, 2, "Regular"),
                    win(0x0409, 16, "Source Han Sans"),
                    win(0x0411, 16, "源ノ角ゴシック"),
                ),
            ),
        )
        val faces = FontFileInfo.read(file)!!.faces
        assertEquals(listOf("源ノ角ゴシック" to "Regular"), faces.map { it.family to it.style })
        assertEquals(
            setOf("FZLanTingHei-B-GBK", "方正兰亭黑_GBK", "Regular", "Source Han Sans", "源ノ角ゴシック"),
            faces.single().names,
        )
    }

    @Test
    fun `只有 Mac 平台的西文名也能读`() {
        val file = write(face(listOf(Name(1, 0, 1, "Old Mac Font"), Name(1, 0, 2, "Bold")), version = 0x4F54544F))
        assertEquals(listOf("Old Mac Font" to "Bold"), FontFileInfo.read(file)!!.faces.map { it.family to it.style })
    }

    @Test
    fun `字体集里的每个字形都读出来`() {
        val bytes = collection(listOf(win(0x0409, 1, "Noto Sans CJK JP")), listOf(win(0x0409, 1, "Noto Sans CJK SC")))
        val faces = FontFileInfo.read(write(bytes))!!.faces
        assertEquals(listOf("Noto Sans CJK JP", "Noto Sans CJK SC"), faces.map { it.family })
    }

    @Test
    fun `读出内置的 Noto Sans CJK 的十个字形`() {
        // 单元测试在模块目录下运行
        val faces = FontFileInfo.read(File("src/main/assets/${BundledFonts.NOTO_SANS_CJK_ASSET}"))!!.faces
        // 前五个是 Sans，后五个是 Sans Mono
        assertEquals(CjkVariant.entries.map { it.familyName }, faces.take(5).map { it.family })
        assertEquals(10, faces.size)
        assertEquals("Regular", faces.first().style)
    }

    @Test
    fun `粗细和可变字体能调的范围，那张表坏了时不影响名字`() {
        val names = listOf(win(0x0409, 1, "Some Font"))
        fun read(vararg tables: Pair<Int, ByteArray>) =
            FontFileInfo.read(write(face(names, tables = tables.toMap())))!!.faces.single()
        assertEquals(700 to null, read(weightTable(700)).run { weight to weights })
        assertEquals(400, read(weightTable(4)).weight)
        assertNull(read(weightTable(0)).weight)
        assertEquals(200..900, read(variationTable("wdth" to 75..100, "wght" to 200..900)).weights)
        assertNull(read(variationTable("wdth" to 75..100)).weights)
        val (tag, cut) = variationTable("wght" to 200..900)
        assertNull(read(tag to cut.copyOf(18)).weights)
    }

    @Test
    fun `不是字体或者文件不完整时返回 null`() {
        assertNull(FontFileInfo.read(write("wOF2 not supported".toByteArray())))
        assertNull(FontFileInfo.read(write(face(listOf(win(0x0409, 1, "Cut"))).copyOf(20))))
        assertNull(FontFileInfo.read(write(face(listOf(win(0x0409, 2, "Only style"))))))
        assertNull(FontFileInfo.read(File(folder.root, "missing.ttf")))
    }

    @Test
    fun `按文件开头判断是不是字体`() {
        assertTrue(FontFileInfo.isFontHeader(0x00010000))
        assertTrue(FontFileInfo.isFontHeader(0x74746366))
        assertFalse(FontFileInfo.isFontHeader(0x774F4632))
    }

    @Test
    fun `文件夹名只留安全的字符`() {
        assertEquals("a1b2-c_d.e", FontDirs.safeName("a1b2-c_d.e"))
        assertEquals("_", FontDirs.safeName(".."))
        assertEquals("a_b", FontDirs.safeName("a/b"))
    }
}
