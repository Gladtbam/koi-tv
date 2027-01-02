package io.github.gladtbam.koi.core.data

import androidx.datastore.core.DataStoreFactory
import java.io.File
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class AccountListsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val file by lazy { File(folder.root, "rewatches.json") }

    private fun TestScope.lists(limit: Int = MAX_REWATCHES) = DataStoreAccountLists(
        DataStoreFactory.create(RewatchesSerializer, scope = backgroundScope, produceFile = { file }),
        limit,
    )

    private fun rewatch(seriesId: String) =
        Rewatch(seriesId, "$seriesId-e1", 1, 1, finished = false, watchedAtMillis = 1_000)

    @Test
    fun `按账号分别记，清空后不留这个账号`() = runTest {
        val lists = lists()
        lists.update("a") { it + rewatch("s1") }
        assertEquals(listOf(rewatch("s2")), lists.update("b") { it + rewatch("s2") })
        assertEquals(emptyList<Rewatch>(), lists.update("a") { emptyList() })
        assertEquals(emptyList<Rewatch>(), lists.of("a").first())
        assertEquals(listOf(rewatch("s2")), lists.of("b").first())
        assertEquals(setOf("b"), StoredJson.decodeFromString(STORED, file.readText()).accounts.keys)
        lists.clear("b")
        assertEquals("{}", file.readText())
    }

    @Test
    fun `太多时忘掉最前面的`() = runTest {
        val many = (0..3).map { rewatch("s$it") }
        assertEquals(many.drop(1), lists(limit = 3).update("a") { many })
    }

    @Test
    fun `写进文件再读回来不变`() = runTest {
        val some = listOf(rewatch("s1"), rewatch("s2").copy(seasonNumber = null, finished = true))
        lists().update("a") { some }
        assertEquals(some, StoredJson.decodeFromString(STORED, file.readText()).accounts["a"])
    }

    private companion object {
        val STORED = StoredAccountLists.serializer(Rewatch.serializer())
    }
}
