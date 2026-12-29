package io.github.gladtbam.koi.feature.search

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 搜索页的每个文件都不能太长，免得长成一个大文件。新功能单独成文件；超过时先从里面拆点东西出去。
 * [exceptions] 里是还没拆的，只往下调：拆小了以后改成现在的行数。
 */
class FileSizeTest {

    private val exceptions = mapOf("SearchScreen.kt" to 599, "SearchViewModel.kt" to 319)

    @Test
    fun `文件不会越来越长`() {
        val files = File("src/main/kotlin").walk().filter { it.extension == "kt" }.toList()
        assertTrue(files.isNotEmpty())
        for (file in files) {
            val lines = file.readLines().size
            val limit = exceptions[file.name] ?: LIMIT
            assertTrue("${file.name} 有 $lines 行，超过了 $limit 行：把新加的单独成文件，不要调高上限", lines <= limit)
        }
    }

    private companion object {
        const val LIMIT = 200
    }
}
