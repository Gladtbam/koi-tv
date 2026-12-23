package io.github.gladtbam.koi.core.data

import androidx.datastore.core.DataStore
import java.io.IOException
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryFallbackDataStoreTest {

    /** 存储满了时和 DataStore 一样：先算出新内容，写文件时才失败。 */
    private class FakeStore : DataStore<List<String>> {
        var full = false
        var slow = false
        override val data = MutableStateFlow(emptyList<String>())
        override suspend fun updateData(transform: suspend (t: List<String>) -> List<String>): List<String> {
            val updated = transform(data.value)
            if (full) throw IOException("No space left on device")
            // 和 DataStore 一样：写文件不跟着调用的那一方取消
            data.value = updated
            if (slow) delay(100)
            return updated
        }
    }

    private val disk = FakeStore()
    private val store = MemoryFallbackDataStore(disk)

    @Test
    fun `存不下时改动留在内存里，有空间后一起存下`() = runTest {
        store.updateData { it + "a" }
        disk.full = true
        store.updateData { it + "b" }
        store.updateData { it + "c" }
        assertEquals(listOf("a", "b", "c"), store.data.first())
        assertEquals(listOf("a"), disk.data.value)

        disk.full = false
        store.updateData { it + "d" }
        assertEquals(listOf("a", "b", "c", "d"), store.data.first())
        assertEquals(listOf("a", "b", "c", "d"), disk.data.value)
    }

    @Test
    fun `要告诉用户时照样抛异常，什么也不改`() = runTest {
        disk.full = true
        val failure = runCatching { store.updateOrThrow { it + "a" } }
        assertTrue(failure.exceptionOrNull() is IOException)
        assertEquals(emptyList<String>(), store.data.first())
    }

    @Test
    fun `写失败过以后，写到一半调用的那一方取消了，读到的仍和文件一致`() = runTest {
        disk.full = true
        store.updateData { it + "a" }
        disk.full = false
        disk.slow = true
        val page = launch { store.updateData { it + "b" } }
        runCurrent()
        page.cancelAndJoin()
        assertEquals(listOf("a", "b"), disk.data.value)
        assertEquals(listOf("a", "b"), store.data.first())
    }
}
