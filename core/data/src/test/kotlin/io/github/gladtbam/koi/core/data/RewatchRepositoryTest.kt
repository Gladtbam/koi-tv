package io.github.gladtbam.koi.core.data

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class RewatchRepositoryTest {

    private fun rewatch(seriesId: String) =
        Rewatch(seriesId, "$seriesId-e1", 1, 1, finished = false, watchedAtMillis = 1_000)

    @Test
    fun `按账号分别记，全部停止后不留这个账号`() {
        val stored = StoredRewatches().with("a", listOf(rewatch("s1"))).with("b", listOf(rewatch("s2")))
        assertEquals(mapOf("b" to listOf(rewatch("s2"))), stored.with("a", emptyList()).accounts)
    }

    @Test
    fun `太多时忘掉最久没看的`() {
        val many = (0..StoredRewatches.LIMIT).map { rewatch("s$it") }
        assertEquals(many.drop(1), StoredRewatches().with("a", many).accounts.getValue("a"))
    }

    @Test
    fun `写进文件再读回来不变`() = runTest {
        val stored =
            StoredRewatches().with("a", listOf(rewatch("s1"), rewatch("s2").copy(seasonNumber = null, finished = true)))
        val bytes = ByteArrayOutputStream().also { StoredRewatchesSerializer.writeTo(stored, it) }.toByteArray()
        assertEquals(stored, StoredRewatchesSerializer.readFrom(ByteArrayInputStream(bytes)))
    }
}
