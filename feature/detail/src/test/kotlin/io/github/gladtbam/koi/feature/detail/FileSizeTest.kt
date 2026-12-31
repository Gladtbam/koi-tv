package io.github.gladtbam.koi.feature.detail

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 详情页和人物页的每个文件都不能太长，免得又长回一个大文件。新功能单独成文件；超过时先从里面拆点东西出去。
 */
class FileSizeTest {

    @Test
    fun `文件不会越来越长`() {
        val files = File("src/main/kotlin").walk().filter { it.extension == "kt" }.toList()
        assertTrue(files.isNotEmpty())
        for (file in files) {
            val lines = file.readLines().size
            assertTrue("${file.name} 有 $lines 行，超过了 $LIMIT 行：把新加的单独成文件，不要调高上限", lines <= LIMIT)
        }
    }

    private companion object {
        const val LIMIT = 310
    }
}
