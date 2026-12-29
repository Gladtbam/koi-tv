package io.github.gladtbam.koi.core.data

import androidx.datastore.core.DataStoreFactory
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DataStoreSearchHistoryRepositoryTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun file() = File(tmp.root, "search_history.json")

    private fun TestScope.repository() = DataStoreSearchHistoryRepository(
        DataStoreFactory.create(
            serializer = StoredSearchHistorySerializer,
            scope = backgroundScope,
            produceFile = { file() },
        ),
    )

    @Test
    fun `最近搜的在前，再搜一次移到最前，不分大小写`() = runTest {
        val repository = repository()
        listOf("冰海", "bhzj", " 冰海 ", "BHZJ", "  ").forEach { repository.record("a", it) }
        assertEquals(listOf("BHZJ", "冰海"), repository.history("a").first())
    }

    @Test
    fun `只留最近十个，各账号分开`() = runTest {
        val repository = repository()
        (1..12).forEach { repository.record("a", "词$it") }
        assertEquals((12 downTo 3).map { "词$it" }, repository.history("a").first())
        assertEquals(emptyList<String>(), repository.history("b").first())
    }

    @Test
    fun `清空后文件里不留痕迹`() = runTest {
        val repository = repository()
        repository.record("a", "冰海")
        repository.clear("a")
        assertEquals(emptyList<String>(), repository.history("a").first())
        assertEquals("{}", file().readText())
    }
}
