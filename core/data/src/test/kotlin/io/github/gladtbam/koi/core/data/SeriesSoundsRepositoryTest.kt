package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.EpisodePrint
import io.github.gladtbam.koi.core.model.RepeatedSound
import io.github.gladtbam.koi.core.model.SeriesSounds
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SeriesSoundsRepositoryTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val server = ServerInfo("server-1", "家里的服务器", "12.0.0", ServerType.JELLYFIN, "http://192.168.1.10:8096")
    private val xiaoming = Session(server, userId = "user-1", userName = "小明", accessToken = "token-1")
    private val xiaohong = Session(server, userId = "user-2", userName = "小红", accessToken = "token-2")
    private var time = 1_000_000L

    private fun repository(maxFiles: Int = 60) =
        FileSeriesSoundsRepository(folder.root, maxFiles, Dispatchers.Unconfined) { time.also { time += 10_000 } }

    private val sounds = SeriesSounds(
        repeated = listOf(RepeatedSound(intArrayOf(1, -2, 3), confirmed = true), RepeatedSound(intArrayOf(4))),
        ending = EpisodePrint("e1", intArrayOf(0, 7)),
    )

    @Test
    fun `存下的原样读回来，各账号、各剧分开`() = runTest {
        repository().update(xiaoming, "剧") { sounds }
        val read = repository().load(xiaoming, "剧")
        assertArrayEquals(intArrayOf(1, -2, 3), read.repeated[0].frames)
        assertTrue(read.repeated[0].confirmed)
        assertFalse(read.repeated[1].confirmed)
        assertNull(read.opening)
        assertEquals("e1", read.ending?.itemId)
        assertArrayEquals(intArrayOf(0, 7), read.ending?.frames)
        assertTrue(repository().load(xiaohong, "剧").repeated.isEmpty())
        assertTrue(repository().load(xiaoming, "别的剧").repeated.isEmpty())
    }

    @Test
    fun `退出账号时只删它的，文件名看不出是谁、是哪部剧`() = runTest {
        val repository = repository()
        repository.update(xiaoming, "剧") { sounds }
        repository.update(xiaohong, "剧") { sounds }
        assertTrue(folder.root.walk().none { "剧" in it.name || "user" in it.name })
        repository.clear(xiaoming.key)
        assertTrue(repository.load(xiaoming, "剧").repeated.isEmpty())
        assertEquals(2, repository.load(xiaohong, "剧").repeated.size)
    }

    @Test
    fun `存满时删掉最久没看的`() = runTest {
        val repository = repository(maxFiles = 2)
        for (group in listOf("一", "二", "三")) repository.update(xiaoming, group) { sounds }
        assertTrue(repository.load(xiaoming, "一").repeated.isEmpty())
        assertEquals(2, repository.load(xiaoming, "三").repeated.size)
    }

    @Test
    fun `文件坏了当作没记过，不照着坏的长度要内存`() = runTest {
        val repository = repository()
        repository.update(xiaoming, "剧") { sounds }
        val file = folder.root.walk().single(File::isFile)
        val good = file.readBytes()
        for (bad in listOf(ByteArray(0), good.copyOf(good.size - 3), ByteArray(64) { 0x7f })) {
            file.writeBytes(bad)
            assertTrue(repository.load(xiaoming, "剧").repeated.isEmpty())
        }
        // 版本号、段数都对，长度是坏的
        file.writeBytes(byteArrayOf(0, 0, 0, 1, 0, 0, 0, 1, 1, 0x7f, 0, 0, 0))
        assertTrue(repository.load(xiaoming, "剧").repeated.isEmpty())
    }

    @Test
    fun `上一集还没比完时，下一集等它的结果`() = runTest {
        val repository = repository()
        val compared = CompletableDeferred<Unit>()
        val updating = async {
            repository.update(xiaoming, "剧") {
                compared.await()
                sounds
            }
        }
        runCurrent()
        val loading = async { repository.load(xiaoming, "剧") }
        runCurrent()
        assertFalse(loading.isCompleted)
        compared.complete(Unit)
        updating.await()
        assertEquals(2, loading.await().repeated.size)
    }
}
