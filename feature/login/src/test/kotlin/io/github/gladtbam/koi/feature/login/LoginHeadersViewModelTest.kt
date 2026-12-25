package io.github.gladtbam.koi.feature.login

import io.github.gladtbam.koi.core.model.HeaderProblem
import io.github.gladtbam.koi.core.model.ServerHeader
import io.github.gladtbam.koi.core.testing.FakeLoginHeaders
import io.github.gladtbam.koi.core.testing.MainDispatcherRule
import io.github.gladtbam.koi.core.ui.HeaderEdit
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class LoginHeadersViewModelTest {

    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val headers = FakeLoginHeaders()
    private val viewModel by lazy { LoginHeadersViewModel(headers) }

    @Test
    fun `添加和删除`() = runTest {
        viewModel.add(" X-Key: ", " a ")
        assertEquals(listOf(ServerHeader("X-Key", "a")), headers.entered)
        assertEquals(listOf("X-Key"), viewModel.uiState.value.names)
        assertTrue(viewModel.uiState.value.result is HeaderEdit.Added)

        viewModel.remove("X-Key")
        assertEquals(emptyList<ServerHeader>(), headers.entered)
        assertTrue(viewModel.uiState.value.result is HeaderEdit.Removed)
    }

    @Test
    fun `不能用的说明原因，不添加；还不知道是哪种服务器，Authorization 可以填`() = runTest {
        viewModel.add("Host", "evil")
        assertEquals(HeaderProblem.RESERVED_NAME, (viewModel.uiState.value.result as HeaderEdit.Refused).problem)
        assertEquals(emptyList<ServerHeader>(), headers.entered)

        viewModel.add("Authorization", "Basic abc")
        assertEquals(listOf("Authorization"), viewModel.uiState.value.names)
    }
}
