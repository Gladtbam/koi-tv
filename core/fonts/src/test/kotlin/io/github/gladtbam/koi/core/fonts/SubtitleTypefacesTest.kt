package io.github.gladtbam.koi.core.fonts

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SubtitleTypefacesTest {

    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var imported: File
    private lateinit var packs: File
    private lateinit var system: File
    private lateinit var places: SubtitleTypefaces.Places

    @Before
    fun setUp() {
        imported = folder.newFolder("fonts")
        packs = folder.newFolder("font-packs")
        system = folder.newFolder("system")
        // 有些设备没有第二个系统字体目录
        places = SubtitleTypefaces.Places(imported, packs, listOf(File(folder.root, "none"), system))
    }

    private fun names(family: String, style: String?) = listOfNotNull(win(0x0409, 1, family), style?.let { win(0x0409, 2, it) })

    /** 五个地区的字形，[count] 是旧版本少几个时。 */
    private fun cjk(count: Int = 5) = collection(*CjkVariant.entries.take(count).map { names(it.familyName, "Regular") }.toTypedArray())

    /** 找到的文件名、第几个字形、是不是粗体。 */
    private fun find(family: String?, bold: Boolean = false, variant: CjkVariant = CjkVariant.SC) =
        places.find(family, bold, variant)?.let { Triple(it.file.name, it.index, it.bold) }

    @Test
    fun `没选字体时用内置的，要粗体又下载了粗体包时用它`() {
        assertNull(find(null))
        assertNull(find(null, bold = true))
        File(packs, FontPack.SANS_BOLD.fileName).writeBytes(cjk())
        assertNull(find(SubstituteRules.NOTO_SANS_CJK))
        assertEquals(Triple(FontPack.SANS_BOLD.fileName, 3, true), find(SubstituteRules.NOTO_SANS_CJK, bold = true, CjkVariant.TC))
    }

    @Test
    fun `宋体先用字体包的，没有时用系统的，系统的没有香港字形时用台湾的`() {
        assertNull(find(SubstituteRules.NOTO_SERIF_CJK))
        File(system, "NotoSerifCJK-Bold.ttc").writeBytes(cjk(4))
        File(system, "NotoSerifCJK-Regular.ttc").writeBytes(cjk(4))
        assertEquals(Triple("NotoSerifCJK-Regular.ttc", 3, false), find(SubstituteRules.NOTO_SERIF_CJK, variant = CjkVariant.HK))
        File(packs, FontPack.SERIF.fileName).writeBytes(cjk())
        assertEquals(Triple(FontPack.SERIF.fileName, 4, false), find(SubstituteRules.NOTO_SERIF_CJK, variant = CjkVariant.HK))
    }

    @Test
    fun `导入的字体按名字找，挑粗细对的、不是斜体的`() {
        File(imported, "a.ttc").writeBytes(collection(names("LXGW", "Bold Italic"), names("LXGW", "Bold"), names("LXGW", "Light")))
        File(imported, "b.ttf").writeBytes(face(names("LXGW", "Regular")))
        File(imported, "c.ttf").writeBytes(face(names("Only Bold", "Heavy")))
        File(imported, "坏的.ttf").writeText("not a font")
        assertEquals(Triple("b.ttf", 0, false), find("lxgw"))
        assertEquals(Triple("a.ttc", 1, true), find("LXGW", bold = true))
        // 只有一种粗细时就用它
        assertEquals(Triple("c.ttf", 0, true), find("Only Bold"))
        assertNull(find("删掉了的"))
    }
}
