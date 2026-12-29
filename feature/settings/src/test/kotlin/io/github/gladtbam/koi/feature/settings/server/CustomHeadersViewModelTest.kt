package io.github.gladtbam.koi.feature.settings.server

import io.github.gladtbam.koi.core.model.HeaderProblem
import io.github.gladtbam.koi.core.model.HeaderRules
import io.github.gladtbam.koi.core.model.ServerHeader
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.testing.FakeCustomHeaders
import io.github.gladtbam.koi.core.testing.FakeSessionRepository
import io.github.gladtbam.koi.core.testing.MainDispatcherRule
import io.github.gladtbam.koi.core.testing.testSession
import io.github.gladtbam.koi.core.ui.HeaderEdit
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class CustomHeadersViewModelTest {

    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val headers = FakeCustomHeaders()
    private val serverId = testSession.server.id

    private fun viewModel(type: ServerType = ServerType.JELLYFIN) = CustomHeadersViewModel(
        FakeSessionRepository(testSession.copy(server = testSession.server.copy(type = type))),
        headers,
    )

    private val CustomHeadersViewModel.problem get() = (uiState.value.result as? HeaderEdit.Refused)?.problem

    @Test
    fun `存到当前账号所在的服务器，界面上只有名称`() = runTest {
        val viewModel = viewModel()
        viewModel.add("X-Key", "a")
        assertEquals(mapOf(serverId to listOf(ServerHeader("X-Key", "a"))), headers.stored.value)
        assertEquals(listOf("X-Key"), viewModel.uiState.value.names)
        assertTrue(viewModel.uiState.value.result is HeaderEdit.Added)

        viewModel.remove("X-Key")
        assertEquals(emptyList<String>(), viewModel.uiState.value.names)
        assertTrue(viewModel.uiState.value.result is HeaderEdit.Removed)
    }

    @Test
    fun `Authorization 在 Jellyfin 上不能添加，在 Emby 上可以`() = runTest {
        val jellyfin = viewModel()
        jellyfin.add("Authorization", "Basic abc")
        assertEquals(HeaderProblem.AUTHORIZATION_ON_JELLYFIN, jellyfin.problem)
        assertTrue(headers.stored.value.isEmpty())

        viewModel(ServerType.EMBY).add("Authorization", "Basic abc")
        assertEquals(listOf(ServerHeader("Authorization", "Basic abc")), headers.stored.value[serverId])
    }

    @Test
    fun `值里有换行、添加太多个时都不存`() = runTest {
        val viewModel = viewModel()
        viewModel.add("X-Key", "a\r\nHost: evil")
        assertEquals(HeaderProblem.INVALID_VALUE, viewModel.problem)
        repeat(HeaderRules.MAX_HEADERS) { viewModel.add("X-$it", "a") }
        viewModel.add("X-More", "a")
        assertEquals(HeaderProblem.TOO_MANY, viewModel.problem)
        assertEquals(HeaderRules.MAX_HEADERS, headers.stored.value[serverId]?.size)
    }
}
