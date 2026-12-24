package io.github.gladtbam.koi.feature.login

import io.github.gladtbam.koi.core.model.QuickConnectState
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.testing.FakeAccountGate
import io.github.gladtbam.koi.core.testing.FakeSessionRepository
import io.github.gladtbam.koi.core.testing.MainDispatcherRule
import io.github.gladtbam.koi.core.testing.testServer
import io.github.gladtbam.koi.core.testing.testSession
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LoginViewModelTest {

    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val authenticator = FakeServerAuthenticator()
    private val sessions = FakeSessionRepository(active = null)

    private val gate = FakeAccountGate(sessions)

    private fun viewModel() = LoginViewModel(testServer, authenticator, gate)

    @Test
    fun `存储空间满了时说明原因，可以再登录`() = runTest {
        gate.full = true
        authenticator.quickConnectStates = flow { emit(QuickConnectState.Authorized(testSession)) }
        val viewModel = viewModel()
        assertEquals(QuickConnectUi.Failed(ServerError.NOT_SAVED), viewModel.uiState.value.quickConnect)
        viewModel.signIn("小明", "密码")
        assertEquals(ServerError.NOT_SAVED, viewModel.uiState.value.error)
        assertFalse(viewModel.uiState.value.signingIn)

        gate.full = false
        viewModel.signIn("小明", "密码")
        assertEquals(testSession.key, viewModel.uiState.value.savedAccount)
    }

    @Test
    fun `服务器没开快速连接时提示改用密码`() = runTest {
        authenticator.quickConnectEnabled = false
        assertEquals(QuickConnectUi.Unavailable, viewModel().uiState.value.quickConnect)
    }

    @Test
    fun `快速连接先显示代码，授权后保存会话`() = runTest {
        authenticator.quickConnectStates = flow {
            emit(QuickConnectState.WaitingForApproval("482913"))
            delay(5_000)
            emit(QuickConnectState.Authorized(testSession))
        }
        val viewModel = viewModel()

        assertEquals(QuickConnectUi.Code("482913"), viewModel.uiState.value.quickConnect)
        assertNull(sessions.active)

        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.signedIn)
        assertEquals(testSession, sessions.active)
    }

    @Test
    fun `密码登录成功后保存会话，并停止等待快速连接`() = runTest {
        var quickConnectStopped = false
        authenticator.quickConnectStates = flow<QuickConnectState> {
            emit(QuickConnectState.WaitingForApproval("482913"))
            awaitCancellation()
        }.onCompletion { quickConnectStopped = true }
        val viewModel = viewModel()

        viewModel.signIn(" 小明 ", "密码")

        assertTrue(viewModel.uiState.value.signedIn)
        assertEquals(testSession, sessions.active)
        assertTrue(quickConnectStopped)
    }

    @Test
    fun `密码错误时显示原因，不保存会话`() = runTest {
        authenticator.signInResult = failure(ServerError.INVALID_CREDENTIALS)
        val viewModel = viewModel()

        viewModel.signIn("小明", "错误密码")

        val state = viewModel.uiState.value
        assertEquals(ServerError.INVALID_CREDENTIALS, state.error)
        assertFalse(state.signingIn)
        assertFalse(state.signedIn)
        assertNull(sessions.active)
    }

    @Test
    fun `快速连接出错后可以重试`() = runTest {
        authenticator.quickConnectStates = flowOf(QuickConnectState.Failed(ServerError.UNREACHABLE))
        val viewModel = viewModel()
        assertEquals(QuickConnectUi.Failed(ServerError.UNREACHABLE), viewModel.uiState.value.quickConnect)

        authenticator.quickConnectStates = flowOf(QuickConnectState.WaitingForApproval("123456"))
        viewModel.startQuickConnect()

        assertEquals(QuickConnectUi.Code("123456"), viewModel.uiState.value.quickConnect)
    }

    @Test
    fun `用户名为空时不发起登录`() = runTest {
        val viewModel = viewModel()
        viewModel.signIn("  ", "密码")
        assertFalse(viewModel.uiState.value.signingIn)
        assertNull(sessions.active)
    }
}
