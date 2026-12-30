package io.github.gladtbam.koi.server.jellyfin

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** 读取媒体库的代码按用处分成几个文件，每个都不能太长：长了就再分出一个。上限只往下调。 */
class FileSizeTest {

    @Test
    fun `媒体库的各个文件不会变得太长`() {
        val files = File("src/main/kotlin/io/github/gladtbam/koi/server/jellyfin").listFiles().orEmpty()
            .filter { "Library" in it.name }
        assertTrue("找到 ${files.size} 个", files.size >= 7)
        val long = files.associate { it.name to it.readLines().size }.filterValues { it > LIMIT }
        assertTrue("超过了 $LIMIT 行：$long。按职责拆开，不要调高上限", long.isEmpty())
    }

    private companion object {
        const val LIMIT = 312
    }
}
