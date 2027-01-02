package io.github.gladtbam.koi.feature.settings.server

import io.github.gladtbam.koi.core.data.LanAddresses
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.testing.FakeSessionRepository
import io.github.gladtbam.koi.core.testing.MainDispatcherRule
import io.github.gladtbam.koi.core.testing.testSession
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LanAddressPromptTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private var found: String? = "http://192.168.1.5:8096"
    private val searched = mutableListOf<ServerInfo>()
    private val asked = mutableListOf<String>()
    private val declined = mutableListOf<String>()
    private var connecting = CompletableDeferred<Boolean>()

    private val addresses = object : LanAddresses {
        override suspend fun find(server: ServerInfo): String? {
            searched += server
            return found
        }

        override suspend fun asked(server: ServerInfo) {
            asked += server.id
        }

        override suspend fun accept(server: ServerInfo, address: String) = connecting.await()

        override suspend fun decline(server: ServerInfo) {
            declined += server.id
        }
    }
    private val sessions = FakeSessionRepository(listOf(testSession), testSession)
    private val viewModel by lazy { LanAddressPromptViewModel(sessions, addresses) }

    private fun TestScope.openKoi() {
        viewModel.setVisible(true)
        advanceTimeBy(LanAddressPromptViewModel.SEARCH_DELAY)
        runCurrent()
    }

    private val step get() = viewModel.question.value?.step

    @Test
    fun `页面显示了一会儿才找，离开了就不找`() = runTest {
        viewModel.setVisible(true)
        advanceTimeBy(1_000)
        viewModel.setVisible(false)
        advanceTimeBy(60_000)
        assertEquals(emptyList<ServerInfo>(), searched)
        openKoi()
        assertEquals(found, viewModel.question.value?.address)
        // 被别的窗口挡着时还没显示出来
        assertEquals(emptyList<String>(), asked)
        viewModel.onShown()
        runCurrent()
        assertEquals(listOf(testSession.server.id), asked)
        // 没回答就离开，回来时还问着
        viewModel.setVisible(false)
        openKoi()
        assertEquals(1, searched.size)
        assertEquals(LanAddressQuestion.Step.ASKING, step)
    }

    @Test
    fun `再找的时候用现在填的地址`() = runTest {
        openKoi()
        connecting.complete(true)
        viewModel.add()
        runCurrent()
        val added = testSession.server.copy(addresses = listOf(found!!, testSession.server.baseUrl))
        sessions.setActive(testSession.copy(server = added))
        viewModel.setVisible(false)
        openKoi()
        assertEquals(added, searched.last())
    }

    @Test
    fun `从加密的外网地址改到不加密的要说明`() {
        val server = testSession.server.copy(baseUrl = "https://media.example.com")
        assertTrue(LanAddressQuestion(server, "http://192.168.1.5:8096").losesEncryption)
        assertFalse(LanAddressQuestion(server, "https://192.168.1.5:8920").losesEncryption)
        assertFalse(
            LanAddressQuestion(server.copy(baseUrl = "http://media.example.com"), "http://nas:8096").losesEncryption,
        )
    }

    @Test
    fun `同意后连上就收起，连不上时说明，可以再试`() = runTest {
        openKoi()
        viewModel.add()
        runCurrent()
        assertEquals(LanAddressQuestion.Step.CONNECTING, step)
        connecting.complete(false)
        runCurrent()
        assertEquals(LanAddressQuestion.Step.FAILED, step)
        connecting = CompletableDeferred(true)
        viewModel.add()
        runCurrent()
        assertNull(viewModel.question.value)
    }

    @Test
    fun `以后再说不记下来，不再询问才记`() = runTest {
        openKoi()
        viewModel.later()
        runCurrent()
        assertNull(viewModel.question.value)
        assertEquals(emptyList<String>(), declined)
        viewModel.setVisible(false)
        openKoi()
        viewModel.never()
        runCurrent()
        assertEquals(listOf(testSession.server.id), declined)
        assertNull(viewModel.question.value)
    }
}
