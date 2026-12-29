package io.github.gladtbam.koi.core.data

import androidx.datastore.core.DataStoreFactory
import io.github.gladtbam.koi.core.model.PinCheck
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SettingsLockTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val server =
        ServerInfo(id = "s", name = "NAS", version = "10.11", type = ServerType.JELLYFIN, baseUrl = "http://nas")
    private val ming = Session(server, userId = "ming", userName = "小明", accessToken = "t1")
    private val hong = Session(server, userId = "hong", userName = "小红", accessToken = "t2")

    private var clock = 0L

    private fun TestScope.stores() = SessionStores(
        DataStoreFactory.create(
            StoredSessionsSerializer,
            scope = backgroundScope,
            produceFile = { File(tmp.root, "sessions.json") },
        ),
    )

    /** 每个锁相当于启动了一次 Koi。 */
    private fun lock(stores: SessionStores) = DefaultSettingsLock(stores) { clock }

    @Test
    fun `没设 PIN 时不锁`() = runTest {
        val lock = lock(stores())
        assertFalse(lock.enabled.first())
        assertFalse(lock.locked.first())
    }

    @Test
    fun `刚设好时还开着，中间没有锁上过，离开设置才锁上`() = runTest {
        val lock = lock(stores())
        val seen = mutableListOf<Boolean>()
        lock.locked.onEach { seen += it }.launchIn(backgroundScope)
        runCurrent()
        lock.setPin("1234")
        lock.enabled.first { it }
        runCurrent()
        assertEquals(listOf(false), seen)

        lock.relock()
        runCurrent()
        assertEquals(listOf(false, true), seen)
        assertEquals(PinCheck.Wrong, lock.unlock("4321"))
        assertTrue(lock.locked.first())
        assertEquals(PinCheck.Right, lock.unlock("1234"))
        assertFalse(lock.locked.first())
        assertFalse(withoutHashes(File(tmp.root, "sessions.json").readText()).contains("1234"))
    }

    @Test
    fun `重新启动 Koi 后又要输`() = runTest {
        val stores = stores()
        lock(stores).setPin("1234")
        assertTrue(lock(stores).locked.first())
    }

    @Test
    fun `离开 Koi 一会儿不用再输，很久才要`() = runTest {
        val lock = lock(stores())
        lock.setPin("1234")
        lock.setForeground(false)
        clock += DefaultAccountGate.ASK_AGAIN_AFTER_MS - 1
        lock.setForeground(true)
        assertFalse(lock.locked.first())
        lock.setForeground(false)
        clock += DefaultAccountGate.ASK_AGAIN_AFTER_MS
        lock.setForeground(true)
        assertTrue(lock.locked.first())
    }

    @Test
    fun `关掉时 PIN 要对，连着输错要等`() = runTest {
        val lock = lock(stores())
        lock.setPin("1234")
        repeat(PinAttempts.FREE_MISSES - 1) { assertEquals(PinCheck.Wrong, lock.clearPin("0000")) }
        assertTrue(lock.clearPin("0000") is PinCheck.Blocked)
        // 等的时候输对的也不算
        assertTrue(lock.clearPin("1234") is PinCheck.Blocked)
        assertTrue(lock.enabled.first())
        clock += PinAttempts.FIRST_WAIT_MS
        assertEquals(PinCheck.Right, lock.clearPin("1234"))
        assertFalse(lock.enabled.first())
        assertFalse(lock.locked.first())
    }

    @Test
    fun `退出最后一个账号时一起去掉，令牌失效或者还有别的账号时留着`() = runTest {
        val stores = stores()
        val lock = lock(stores)
        stores.setActive(ming)
        stores.setActive(hong)
        lock.setPin("1234")
        stores.remove(hong.key, next = ming.key)
        assertTrue(lock.enabled.first())
        stores.expire(ming.key)
        assertTrue(lock.enabled.first())
        stores.setActive(ming)
        stores.remove(ming.key, next = null)
        assertFalse(lock.enabled.first())
    }
}
