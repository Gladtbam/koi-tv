package io.github.gladtbam.koi.core.data

import androidx.datastore.core.DataStoreFactory
import io.github.gladtbam.koi.core.model.PinCheck
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import java.io.File
import kotlinx.coroutines.ExperimentalCoroutinesApi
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

@OptIn(ExperimentalCoroutinesApi::class)
class AccountGateTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val server =
        ServerInfo(id = "s", name = "NAS", version = "10.11", type = ServerType.JELLYFIN, baseUrl = "http://nas")
    private val ming = Session(server, userId = "ming", userName = "小明", accessToken = "t1")
    private val hong = Session(server, userId = "hong", userName = "小红", accessToken = "t2")

    private var clock = 0L

    private inner class Fixture(scope: TestScope) {
        val sessions = SessionStores(
            DataStoreFactory.create(
                serializer = StoredSessionsSerializer,
                scope = scope.backgroundScope,
                produceFile = { File(tmp.root, "sessions.json") },
            ),
        )

        /** 每个关口相当于启动了一次 Koi。 */
        fun open(scope: TestScope) = DefaultAccountGate(sessions, sessions, scope.backgroundScope) { clock }
    }

    /** 收集关口状态，看中间有没有闪过别的页面。 */
    private fun TestScope.record(gate: AccountGate): List<AccountGateState> {
        val seen = mutableListOf<AccountGateState>()
        gate.state.onEach { seen += it }.launchIn(backgroundScope)
        runCurrent()
        return seen
    }

    @Test
    fun `只有一个没设 PIN 的账号时直接进去`() = runTest {
        val fixture = Fixture(this)
        assertEquals(AccountGateState.SignedOut, fixture.open(this).state.first())
        fixture.sessions.setActive(ming)
        assertEquals(AccountGateState.Entered(ming.key), fixture.open(this).state.first())
    }

    @Test
    fun `有两个账号时先选谁在看，关掉设置后直接用上次的`() = runTest {
        val fixture = Fixture(this)
        fixture.sessions.setActive(ming)
        fixture.sessions.setActive(hong)
        val gate = fixture.open(this)
        val seen = record(gate)
        assertEquals(PinCheck.Right, gate.enter(ming.key))
        runCurrent()
        // 选的不是上次用的账号：中间不能先进上次的首页
        assertEquals(listOf(AccountGateState.Choosing, AccountGateState.Entered(ming.key)), seen)

        gate.setAskOnStart(false)
        assertEquals(AccountGateState.Entered(ming.key), fixture.open(this).state.first())
    }

    @Test
    fun `设了 PIN 的账号要输对才能进，用过的 PIN 下次启动还要输`() = runTest {
        val fixture = Fixture(this)
        fixture.sessions.setActive(ming)
        fixture.open(this).apply {
            state.first()
            setPin(ming.key, "1234")
            // 正在用的账号设了 PIN 不会马上被锁在外面
            assertEquals(AccountGateState.Entered(ming.key), state.first())
        }
        val gate = fixture.open(this)
        assertEquals(AccountGateState.Choosing, gate.state.first())
        assertFalse(gate.isOpen(ming.key))
        assertEquals(PinCheck.Wrong, gate.enter(ming.key))
        assertEquals(PinCheck.Wrong, gate.enter(ming.key, "4321"))
        assertEquals(AccountGateState.Choosing, gate.state.first())
        assertEquals(PinCheck.Right, gate.enter(ming.key, "1234"))
        assertEquals(AccountGateState.Entered(ming.key), gate.state.first())
        assertTrue(gate.isOpen(ming.key))
        assertFalse(withoutHashes(File(tmp.root, "sessions.json").readText()).contains("1234"))
    }

    @Test
    fun `在设置里从有 PIN 的账号换到另一个，中间不闪选账号的页面`() = runTest {
        val fixture = Fixture(this)
        fixture.sessions.setActive(hong)
        fixture.sessions.setActive(ming)
        val gate = fixture.open(this)
        gate.setPin(ming.key, "1234")
        gate.enter(ming.key, "1234")
        val seen = record(gate)
        assertEquals(PinCheck.Right, gate.enter(hong.key))
        runCurrent()
        assertEquals(listOf(AccountGateState.Entered(ming.key), AccountGateState.Entered(hong.key)), seen)
    }

    @Test
    fun `退出后下一个账号有 PIN 时回到选账号，没有时直接换过去`() = runTest {
        val fixture = Fixture(this)
        fixture.sessions.setActive(ming)
        val gate = fixture.open(this)
        gate.state.first()
        gate.setPin(ming.key, "1234")
        gate.signIn(hong)
        gate.leave(hong.key, next = ming.key)
        assertEquals(AccountGateState.Choosing, gate.state.first())

        gate.clearPin(ming.key, "1234")
        gate.enter(ming.key)
        gate.signIn(hong)
        gate.leave(hong.key, next = ming.key)
        assertEquals(AccountGateState.Entered(ming.key), gate.state.first())
    }

    @Test
    fun `退出要等服务器，等的时候换到了别的账号就留在那里`() = runTest {
        val fixture = Fixture(this)
        fixture.sessions.setActive(ming)
        fixture.sessions.setActive(hong)
        val gate = fixture.open(this)
        gate.setPin(ming.key, "1234")
        gate.enter(hong.key)
        val seen = record(gate)
        gate.enter(ming.key, "1234")
        runCurrent()
        gate.leave(hong.key, next = ming.key)
        runCurrent()
        assertEquals(listOf(AccountGateState.Entered(hong.key), AccountGateState.Entered(ming.key)), seen)
    }

    @Test
    fun `重新登录会去掉忘记的 PIN，登录失效时也回到选账号`() = runTest {
        val fixture = Fixture(this)
        fixture.sessions.setActive(ming)
        fixture.sessions.setActive(hong)
        val gate = fixture.open(this)
        gate.setPin(hong.key, "1234")
        assertEquals(AccountGateState.Choosing, gate.state.first())
        gate.signIn(hong.copy(accessToken = "t3"))
        assertEquals(AccountGateState.Entered(hong.key), gate.state.first())
        assertEquals(emptySet<String>(), gate.settings.first().locked)

        fixture.sessions.expire(hong.copy(accessToken = "t3"))
        assertEquals(AccountGateState.Choosing, gate.state.first())
    }

    @Test
    fun `离开半小时以上再回来重新选，短暂离开不用`() = runTest {
        val fixture = Fixture(this)
        fixture.sessions.setActive(ming)
        fixture.sessions.setActive(hong)
        val gate = fixture.open(this)
        gate.state.first()
        gate.enter(hong.key)
        gate.setForeground(true)
        gate.setForeground(false)
        clock += DefaultAccountGate.ASK_AGAIN_AFTER_MS - 1
        gate.setForeground(true)
        runCurrent()
        assertEquals(AccountGateState.Entered(hong.key), gate.state.first())
        gate.setForeground(false)
        clock += DefaultAccountGate.ASK_AGAIN_AFTER_MS
        gate.setForeground(true)
        runCurrent()
        assertEquals(AccountGateState.Choosing, gate.state.first())
    }

    @Test
    fun `离开太久、还没回来时（放着屏保）有 PIN 的账号也算上了锁`() = runTest {
        val fixture = Fixture(this)
        fixture.sessions.setActive(ming)
        val gate = fixture.open(this)
        gate.setPin(ming.key, "1234")
        gate.enter(ming.key, "1234")
        gate.setForeground(true)
        gate.setForeground(false)
        clock += DefaultAccountGate.ASK_AGAIN_AFTER_MS - 1
        assertTrue(gate.isOpen(ming.key))
        clock += 1
        assertFalse(gate.isOpen(ming.key))
    }

    @Test
    fun `PIN 不对时不能去掉`() = runTest {
        val fixture = Fixture(this)
        fixture.sessions.setActive(ming)
        val gate = fixture.open(this)
        gate.setPin(ming.key, "1234")
        assertEquals(PinCheck.Wrong, gate.clearPin(ming.key, "0000"))
        assertEquals(setOf(ming.key), gate.settings.first().locked)
    }

    @Test
    fun `连着输错五次后要等，期间输对了也不行，越错等得越久`() = runTest {
        val fixture = Fixture(this)
        fixture.sessions.setActive(ming)
        fixture.sessions.setActive(hong)
        val gate = fixture.open(this)
        gate.setPin(ming.key, "1234")
        repeat(4) { assertEquals(PinCheck.Wrong, gate.enter(ming.key, "0000")) }
        assertEquals(PinCheck.Blocked(30_000), gate.enter(ming.key, "0000"))
        clock += 10_000
        assertEquals(PinCheck.Blocked(20_000), gate.enter(ming.key, "1234"))
        // 去掉 PIN 时核对的是同一个 PIN，不能换个地方接着试
        assertEquals(PinCheck.Blocked(20_000), gate.clearPin(ming.key, "1234"))
        assertEquals(PinCheck.Right, gate.enter(hong.key))
        clock += 20_000
        assertEquals(PinCheck.Blocked(60_000), gate.enter(ming.key, "0000"))
        repeat(20) {
            clock += 24 * 3_600_000L
            gate.enter(ming.key, "0000")
        }
        assertEquals(PinCheck.Blocked(16 * 60_000), gate.enter(ming.key, "0000"))

        clock += 16 * 60_000
        assertEquals(PinCheck.Right, gate.enter(ming.key, "1234"))
        assertEquals(PinCheck.Wrong, gate.enter(ming.key, "0000"))
    }
}
