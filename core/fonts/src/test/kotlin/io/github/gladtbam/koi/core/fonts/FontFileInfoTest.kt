package io.github.gladtbam.koi.core.fonts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File

class FontFileInfoTest {

    @get:Rule
    val folder = TemporaryFolder()

    /** 名字表里的一条：平台、语言、名字编号、文字。 */
    private data class Name(val platform: Int, val language: Int, val nameId: Int, val text: String)

    private fun win(language: Int, nameId: Int, text: String) = Name(3, language, nameId, text)

    /** 只有名字表的最小字体，名字表从 [base] 偏移处开始算（字体集里每个字形的位置不同）。 */
    private fun face(names: List<Name>, base: Int = 0, version: Int = 0x00010000): ByteArray {
        val strings = names.map {
            if (it.platform == 1) it.text.toByteArray(Charsets.ISO_8859_1) else it.text.toByteArray(Charsets.UTF_16BE)
        }
        val tableOffset = base + 12 + 16
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).run {
            writeInt(version)
            writeShort(1)
            writeShort(0); writeShort(0); writeShort(0)
            writeInt(0x6E616D65); writeInt(0); writeInt(tableOffset); writeInt(0)
            writeShort(0)
            writeShort(names.size)
            writeShort(6 + 12 * names.size)
            var offset = 0
            names.forEachIndexed { i, name ->
                writeShort(name.platform); writeShort(if (name.platform == 1) 0 else 1)
                writeShort(name.language); writeShort(name.nameId)
                writeShort(strings[i].size); writeShort(offset)
                offset += strings[i].size
            }
            strings.forEach { write(it) }
        }
        return bytes.toByteArray()
    }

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
        assertEquals(listOf(FontFace("源ノ角ゴシック", "Regular")), faces)
    }

    @Test
    fun `只有 Mac 平台的西文名也能读`() {
        val file = write(face(listOf(Name(1, 0, 1, "Old Mac Font"), Name(1, 0, 2, "Bold")), version = 0x4F54544F))
        assertEquals(listOf(FontFace("Old Mac Font", "Bold")), FontFileInfo.read(file)!!.faces)
    }

    @Test
    fun `字体集里的每个字形都读出来`() {
        val first = face(listOf(win(0x0409, 1, "Noto Sans CJK JP")), base = 20)
        val second = face(listOf(win(0x0409, 1, "Noto Sans CJK SC")), base = 20 + first.size)
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).run {
            writeInt(0x74746366)
            writeInt(0x00010000)
            writeInt(2)
            writeInt(20)
            writeInt(20 + first.size)
            write(first)
            write(second)
        }
        val faces = FontFileInfo.read(write(bytes.toByteArray()))!!.faces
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
