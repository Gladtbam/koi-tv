package io.github.gladtbam.koi.server.jellyfin

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** 各种媒体库的请求都在这一个文件里，已经够长了。要加新的请求时单独成文件，由它转过去。上限只往下调：拆小了以后改成现在的行数。 */
class FileSizeTest {

    @Test
    fun `JellyfinLibraryService 不再变长`() {
        val lines =
            File("src/main/kotlin/io/github/gladtbam/koi/server/jellyfin/JellyfinLibraryService.kt").readLines().size
        assertTrue("JellyfinLibraryService.kt 有 $lines 行，超过了 $LIMIT 行：把新加的单独成文件，不要调高上限", lines <= LIMIT)
    }

    private companion object {
        const val LIMIT = 903
    }
}
