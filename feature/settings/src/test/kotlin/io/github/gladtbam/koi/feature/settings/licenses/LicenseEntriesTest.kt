package io.github.gladtbam.koi.feature.settings.licenses

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LicenseEntriesTest {

    /** 单元测试在模块目录里运行。assets 路径对应到仓库里的文件。 */
    private fun sourceOf(asset: String): File = when {
        asset == "licenses/gpl-3.0.txt" -> File("../../LICENSE")
        asset.startsWith("fonts/") -> File("../../core/fonts/src/main/assets/$asset")
        else -> File("src/main/assets/$asset")
    }

    @Test
    fun `每一项的许可证原文都在`() {
        for (entry in LicenseEntries) {
            val file = sourceOf(entry.asset)
            assertTrue("${entry.id}：找不到 ${file.path}", file.isFile && file.length() > 0)
        }
    }

    @Test
    fun `assets 里的原文都有人用`() {
        val used = LicenseEntries.map { it.asset }.toSet()
        val files = File("src/main/assets/licenses").listFiles().orEmpty().map { "licenses/${it.name}" }
        assertTrue(files.isNotEmpty())
        for (file in files) assertTrue("$file 没有对应的条目", file in used)
    }

    @Test
    fun `id 不重复，第一项是 Koi 自己`() {
        val ids = LicenseEntries.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        assertEquals("koi", ids.first())
        assertEquals("GPL-3.0-or-later", LicenseEntries.first().license)
    }

    @Test
    fun `按 id 找条目`() {
        assertEquals("FreeType", licenseEntry("freetype")?.name)
        assertEquals(null, licenseEntry("不存在"))
    }

    @Test
    fun `制表符展开到 8 列对齐`() {
        assertEquals("        GNU", expandTabs("\tGNU"))
        assertEquals("ab      c\n        d", expandTabs("ab\tc\n\td"))
        assertEquals("没有制表符", expandTabs("没有制表符"))
    }
}
