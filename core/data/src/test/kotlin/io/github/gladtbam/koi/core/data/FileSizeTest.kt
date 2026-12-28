package io.github.gladtbam.koi.core.data

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 会话文件里的内容分给几个仓库管，它们不能再长回一个大类。要存新的东西时，按谁来用放进对应的那个，或者另建一个。
 * 上限只往下调，和播放页的 FileSizeTest 一样。
 */
class FileSizeTest {

    private val limits = mapOf(
        "DataStoreSessionRepository.kt" to 115,
        "DataStoreAccountStore.kt" to 60,
        "DataStoreServerAddressStore.kt" to 60,
        "DataStoreRouteSettings.kt" to 50,
        "StoredSessions.kt" to 130,
    )

    @Test
    fun `管会话文件的几个类不再变长`() {
        for ((name, limit) in limits) {
            val lines = File("src/main/kotlin/io/github/gladtbam/koi/core/data/$name").readLines().size
            assertTrue("$name 有 $lines 行，超过了 $limit 行：把新加的单独成类，不要调高上限", lines <= limit)
        }
    }
}
