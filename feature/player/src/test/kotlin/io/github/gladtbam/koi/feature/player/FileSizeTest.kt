package io.github.gladtbam.koi.feature.player

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 播放页的文件不能越来越长。新功能单独成类、带着测试，大文件里只留接线；实在要加几行时先从里面拆点东西出去。
 * 上限只往下调：拆小了以后把它改成现在的行数。
 */
class FileSizeTest {

    /** 已经比 [LIMIT] 长的文件，各自不能再长。 */
    private val limits = mapOf(
        "PlayerViewModel.kt" to 803,
        "PlayerControls.kt" to 523,
        "PlaybackInfoPanel.kt" to 520,
        "CastViewModel.kt" to 511,
        "PlayerUiState.kt" to 470,
        "PlayerScreen.kt" to 444,
        "OsdRows.kt" to 360,
        "VideoLayer.kt" to 350,
        "GroupFollower.kt" to 341,
        "ItemSwitcher.kt" to 330,
        "SourceSwitcher.kt" to 304,
    )

    @Test
    fun `播放页的文件不再变长`() {
        val files = File("src/main/kotlin").walk().filter { it.extension == "kt" }.toList()
        assertEquals("上限里有已经不在的文件", emptySet<String>(), limits.keys - files.map { it.name }.toSet())
        for (file in files) {
            val lines = file.readLines().size
            val limit = limits[file.name] ?: LIMIT
            assertTrue("${file.name} 有 $lines 行，超过了 $limit 行：把新加的单独成类，不要调高上限", lines <= limit)
        }
    }

    private companion object {
        const val LIMIT = 300
    }
}
