package io.github.gladtbam.koi.feature.player

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 播放页的几个大文件不能再变长。新功能单独成类、带着测试，这里只留接线；实在要加几行时先从里面拆点东西出去。
 * 上限只往下调：拆小了以后把它改成现在的行数。
 */
class FileSizeTest {

    private val limits = mapOf(
        "PlayerViewModel.kt" to 2170,
        "PlayerScreen.kt" to 490,
        "PlayerControls.kt" to 690,
    )

    @Test
    fun `播放页的大文件不再变长`() {
        for ((name, limit) in limits) {
            val lines = File("src/main/kotlin/io/github/gladtbam/koi/feature/player/$name").readLines().size
            assertTrue("$name 有 $lines 行，超过了 $limit 行：把新加的单独成类，不要调高上限", lines <= limit)
        }
    }
}
