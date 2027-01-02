package io.github.gladtbam.koi.feature.detail

import io.github.gladtbam.koi.core.data.CollectionIndex
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.testing.testSession
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class RelatedTitlesTest {
    private val service = FakeMediaLibraryService()

    /** 名叫 [name] 的合集，按上映时间有 [numbers] 这几部。 */
    private fun collection(name: String, numbers: Iterable<Int>): MediaItem {
        service.collectionContents[name] = ServerResult.Success(numbers.map { "m$it" })
        for (number in numbers) {
            service.itemsById["m$number"] = MediaItem(id = "m$number", type = MediaType.MOVIE, name = "第 $number 部")
        }
        return MediaItem(id = name, type = MediaType.FOLDER, name = name)
    }

    private suspend fun TestScope.rows(itemId: String): Map<String, List<Int>> =
        RelatedTitles(service, CollectionIndex(service, backgroundScope, { 0 }))
            .collections(testSession, itemId).orEmpty()
            .associate { row -> row.collection.name to row.items.map { it.id.drop(1).toInt() } }

    @Test
    fun `合集多时先列小的`() = runTest {
        service.collections = ServerResult.Success(
            listOf(
                collection("A 全部电影", 1..200),
                collection("B 某年上映", 1..40),
                collection("C 片厂", 1..20),
                collection("D 系列", 1..3),
            ),
        )
        assertEquals(listOf("D 系列", "C 片厂", "B 某年上映"), rows("m2").keys.toList())
    }

    @Test
    fun `合集很大时只列它前后的`() = runTest {
        service.collections = ServerResult.Success(listOf(collection("全部电影", 1..200)))
        assertEquals((85..99) + (101..115), rows("m100").values.single())
        assertEquals((2..31).toList(), rows("m1").values.single())
        assertEquals((170..199).toList(), rows("m200").values.single())
    }

    @Test
    fun `只有它自己的合集不占位子`() = runTest {
        val alone = listOf("A 单片", "B 标签", "C 导演").map { collection(it, 2..2) }
        service.collections = ServerResult.Success(alone + collection("D 系列", 1..3))
        assertEquals(mapOf("D 系列" to listOf(1, 3)), rows("m2"))
    }
}
