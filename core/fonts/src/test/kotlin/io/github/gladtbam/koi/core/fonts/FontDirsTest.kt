package io.github.gladtbam.koi.core.fonts

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FontDirsTest {

    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun `只删很久没动过的半截文件，正在写的留着`() {
        val staging = folder.newFolder(".staging")
        val now = 10 * 60 * 60 * 1000L
        val stale = File(staging, "import1.tmp").apply {
            writeText("x")
            setLastModified(now - 2 * 60 * 60 * 1000L)
        }
        val fresh = File(staging, "pack-a.part").apply {
            writeText("x")
            setLastModified(now - 60 * 1000L)
        }
        FontDirs.clearStaleStaging(staging, nowMillis = now)
        assertEquals(false, stale.exists())
        assertEquals(true, fresh.exists())
    }

    @Test
    fun `文件夹不存在时什么也不做`() {
        FontDirs.clearStaleStaging(File(folder.root, "missing"))
    }
}
