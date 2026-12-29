package io.github.gladtbam.koi.feature.settings.sync

import io.github.gladtbam.koi.core.data.sync.SettingsSide
import io.github.gladtbam.koi.core.data.sync.SettingsSync
import io.github.gladtbam.koi.core.data.sync.SyncStatus
import io.github.gladtbam.koi.core.data.sync.TurnOnResult
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.testing.FakeSessionRepository
import io.github.gladtbam.koi.core.testing.MainDispatcherRule
import io.github.gladtbam.koi.core.testing.unused
import io.github.gladtbam.koi.feature.settings.xiaohong
import io.github.gladtbam.koi.feature.settings.xiaoming
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class SettingsSyncViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private class Sync : SettingsSync by unused() {
        val enabled = MutableStateFlow(emptySet<String>())
        val asked = mutableListOf<Pair<String, SettingsSide?>>()
        var answer: suspend (SettingsSide?) -> TurnOnResult = { TurnOnResult.Done }
        var clearError: ServerError? = null

        override fun status(accountKey: String): Flow<SyncStatus> =
            enabled.map { if (accountKey in it) SyncStatus.ON else SyncStatus.OFF }

        override suspend fun turnOn(session: Session, keep: SettingsSide?): TurnOnResult {
            asked += session.key to keep
            return answer(keep).also { result -> if (result == TurnOnResult.Done) enabled.update { it + session.key } }
        }

        override suspend fun turnOff(accountKey: String) = enabled.update { it - accountKey }

        override suspend fun clearServer(session: Session): ServerError? {
            if (clearError == null) turnOff(session.key)
            return clearError
        }
    }

    private val sync = Sync()
    private val sessions = FakeSessionRepository(listOf(xiaoming, xiaohong), active = xiaohong)
    private val viewModel by lazy { SettingsSyncViewModel(sessions, sync) }
    private val state get() = viewModel.uiState.value

    @Test
    fun `开关的是当前账号，换了账号显示那个账号的`() = runTest {
        assertEquals(SyncStatus.OFF, state.status)
        viewModel.setEnabled(true)
        assertEquals(SyncStatus.ON, state.status)
        assertEquals(listOf<Pair<String, SettingsSide?>>(xiaohong.key to null), sync.asked)

        sessions.switchTo(xiaoming.key)
        assertEquals(SyncStatus.OFF, state.status)
        sessions.switchTo(xiaohong.key)
        viewModel.setEnabled(false)
        assertEquals(SyncStatus.OFF, state.status)
    }

    @Test
    fun `关掉以后还能清除，别的电视清除了也不去掉这一行`() {
        assertFalse(state.canClear)
        viewModel.setEnabled(true)
        viewModel.setEnabled(false)
        assertTrue(state.canClear)
        viewModel.clearServer()
        assertEquals(SyncStep.CLEARED, state.step)
    }

    @Test
    fun `服务器上已经有时等着选，选了才开`() {
        sync.answer = { keep -> if (keep == null) TurnOnResult.Choose else TurnOnResult.Done }
        viewModel.setEnabled(true)
        assertEquals(SyncStep.CHOOSING, state.step)
        viewModel.cancelChoosing()
        assertEquals(SettingsSyncUiState(), state)

        viewModel.setEnabled(true)
        viewModel.choose(SettingsSide.THIS_TV)
        assertEquals(SettingsSyncUiState(SyncStatus.ON, canClear = true), state)
        assertEquals(SettingsSide.THIS_TV, sync.asked.last().second)
    }

    @Test
    fun `没开成时说明原因，还是关着`() {
        sync.answer = { TurnOnResult.Failed(ServerError.UNREACHABLE) }
        viewModel.setEnabled(true)
        assertEquals(SettingsSyncUiState(SyncStatus.OFF, SyncStep.NOT_TURNED_ON, unreachable = true), state)
        sync.answer = { TurnOnResult.Failed(ServerError.NOT_ALLOWED) }
        viewModel.setEnabled(true)
        assertEquals(SettingsSyncUiState(SyncStatus.OFF, SyncStep.NOT_TURNED_ON, unreachable = false), state)
    }

    @Test
    fun `正在开的时候再按没有反应`() {
        val slow = CompletableDeferred<TurnOnResult>()
        sync.answer = { slow.await() }
        viewModel.setEnabled(true)
        viewModel.setEnabled(true)
        assertEquals(SyncStep.TURNING_ON, state.step)
        slow.complete(TurnOnResult.Done)
        assertEquals(SettingsSyncUiState(SyncStatus.ON, canClear = true), state)
        assertEquals(1, sync.asked.size)
    }

    @Test
    fun `清除后同步关掉，这一行先留着，没清除成时照旧开着`() {
        viewModel.setEnabled(true)
        sync.clearError = ServerError.UNREACHABLE
        viewModel.clearServer()
        assertEquals(
            SettingsSyncUiState(SyncStatus.ON, SyncStep.NOT_CLEARED, unreachable = true, canClear = true),
            state,
        )

        sync.clearError = null
        viewModel.clearServer()
        assertEquals(SettingsSyncUiState(SyncStatus.OFF, SyncStep.CLEARED, canClear = true), state)
    }
}
