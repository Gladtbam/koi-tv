package io.github.gladtbam.koi

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** 所有页面在这里接到一起，每加一页都会变长。要加新的页面时，按功能把一组页面拆成单独的文件。上限只往下调：拆小了以后改成现在的行数。 */
class FileSizeTest {

    @Test
    fun `KoiNavigation 不再变长`() {
        val lines = File("src/main/kotlin/io/github/gladtbam/koi/ui/KoiNavigation.kt").readLines().size
        assertTrue("KoiNavigation.kt 有 $lines 行，超过了 $LIMIT 行：把新加的单独成文件，不要调高上限", lines <= LIMIT)
    }

    private companion object {
        const val LIMIT = 486
    }
}
