package io.github.gladtbam.koi.feature.settings.quickconnect

import io.github.gladtbam.koi.core.model.PinCheck
import io.github.gladtbam.koi.core.model.ServerAuthenticator
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.testing.FakeAccountGate
import io.github.gladtbam.koi.core.testing.FakeSessionRepository
import io.github.gladtbam.koi.core.testing.MainDispatcherRule
import io.github.gladtbam.koi.core.testing.unused
import io.github.gladtbam.koi.feature.settings.xiaohong
import io.github.gladtbam.koi.feature.settings.xiaoming
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class QuickConnectApprovalViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private class Server(var enabled: Boolean = true) : ServerAuthenticator by unused() {
        var answer: suspend () -> ServerResult<Boolean> = { ServerResult.Success(true) }
        val approved = mutableListOf<Pair<Session, String>>()

        override suspend fun isQuickConnectEnabled(server: ServerInfo) = enabled

        override suspend fun approveQuickConnect(session: Session, code: String): ServerResult<Boolean> {
            approved += session to code
            return answer()
        }
    }

    private val server = Server()
    private val sessions = FakeSessionRepository(listOf(xiaoming, xiaohong), active = xiaohong)
    private val gate = FakeAccountGate(sessions)

    private fun viewModel() = QuickConnectApprovalViewModel(sessions, gate, server)

    @Test
    fun `服务器没开快速连接时没有这一项`() {
        assertTrue(viewModel().available.value)
        server.enabled = false
        assertFalse(viewModel().available.value)
    }

    @Test
    fun `确认之后才发出去，批准的是当前账号`() {
        val viewModel = viewModel()
        viewModel.start()
        viewModel.enterCode("123456")

        assertEquals(xiaohong, (viewModel.step.value as ApprovalStep.Confirm).session)
        assertEquals(emptyList<Any>(), server.approved)
        viewModel.approve()

        assertEquals(listOf(xiaohong to "123456"), server.approved)
        assertEquals(ApprovalStep.Approved(xiaohong), viewModel.step.value)
        viewModel.dismiss()
        assertNull(viewModel.step.value)
    }

    @Test
    fun `账号有 PIN 时先输对 PIN 才能输代码`() = runTest {
        gate.setPin(xiaohong.key, "1234")
        val viewModel = viewModel()
        viewModel.start()
        viewModel.enterCode("123456")
        assertEquals(ApprovalStep.EnterPin(xiaohong), viewModel.step.value)

        assertEquals(PinCheck.Wrong, viewModel.enterPin("0000"))
        assertEquals(ApprovalStep.EnterPin(xiaohong), viewModel.step.value)

        assertEquals(PinCheck.Right, viewModel.enterPin("1234"))
        assertEquals(ApprovalStep.EnterCode(xiaohong), viewModel.step.value)
        assertEquals(xiaohong.key, sessions.activeKey)
    }

    @Test
    fun `代码不对时可以重新输入`() {
        server.answer = { ServerResult.Success(false) }
        val viewModel = viewModel()
        viewModel.start()
        viewModel.enterCode("123456")
        viewModel.approve()
        assertEquals(ApprovalStep.Failed(xiaohong, error = null), viewModel.step.value)

        viewModel.retype()
        assertEquals(ApprovalStep.EnterCode(xiaohong), viewModel.step.value)
    }

    @Test
    fun `连不上和关了快速连接时说明原因，不退出账号`() {
        for (error in listOf(ServerError.UNREACHABLE, ServerError.QUICK_CONNECT_DISABLED, ServerError.UNKNOWN)) {
            server.answer = { ServerResult.Failure(error) }
            val viewModel = viewModel()
            viewModel.start()
            viewModel.enterCode("123456")
            viewModel.approve()
            assertEquals(ApprovalStep.Failed(xiaohong, error), viewModel.step.value)
        }
        assertEquals(xiaohong.key, sessions.activeKey)
    }

    @Test
    fun `令牌真的失效时退出账号`() {
        server.answer = { ServerResult.Failure(ServerError.SESSION_EXPIRED) }
        val viewModel = viewModel()
        viewModel.start()
        viewModel.enterCode("123456")
        viewModel.approve()
        assertNull(viewModel.step.value)
        assertEquals(listOf(xiaoming.key), sessions.savedKeys)
    }

    @Test
    fun `正在发送时不能关掉，也不会再发一次`() {
        val answer = CompletableDeferred<ServerResult<Boolean>>()
        server.answer = { answer.await() }
        val viewModel = viewModel()
        viewModel.start()
        viewModel.enterCode("123456")
        viewModel.approve()
        viewModel.approve()
        viewModel.dismiss()

        assertEquals(ApprovalStep.Sending(xiaohong), viewModel.step.value)
        assertEquals(1, server.approved.size)
        answer.complete(ServerResult.Success(true))
        assertEquals(ApprovalStep.Approved(xiaohong), viewModel.step.value)
    }
}
