package io.github.gladtbam.koi.player.engine

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 播放器的文件不能越来越长。新功能单独成类、带着测试，[KoiPlayerFactory] 里只留接线；实在要加几行时先从里面拆点东西出去。
 * 上限只往下调：拆小了以后把它改成现在的行数。
 */
class FileSizeTest {

    /** 已经比 [LIMIT] 长的文件，各自不能再长。 */
    private val limits = mapOf(
        "AssPrerenderer.kt" to 564,
        "DiskBuffer.kt" to 420,
        "AssOverlayRenderer.kt" to 440,
        "KoiPlayback.kt" to 370,
        "EarlierLines.kt" to 360,
        "ServerHttpDataSource.kt" to 355,
        "KoiMatroskaExtractor.kt" to 355,
        "DeviceDecoderSupport.kt" to 350,
        "FrameAdvancer.kt" to 325,
        "KoiPlayerFactory.kt" to 303,
    )

    @Test
    fun `播放器的文件不再变长`() {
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
