package io.github.gladtbam.koi.feature.settings.server

import io.github.gladtbam.koi.core.data.MovedAddress
import io.github.gladtbam.koi.core.data.ServerAddresses
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.testing.FakeSessionRepository
import io.github.gladtbam.koi.core.testing.MainDispatcherRule
import io.github.gladtbam.koi.core.testing.unused
import io.github.gladtbam.koi.feature.settings.xiaoming
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class MovedServerPromptTest {

    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val moved = MovedAddress("https://old.example.com", "https://new.example.com")

    /** 换到新地址的结果，一次一个。 */
    private var answer = CompletableDeferred<Boolean>()
    private val followed = mutableListOf<MovedAddress>()

    private val addresses = object : ServerAddresses by unused() {
        override val moved = MutableStateFlow(emptyMap<String, MovedAddress>())
        override suspend fun follow(server: ServerInfo, moved: MovedAddress): Boolean {
            followed += moved
            return answer.await().also { if (it) this.moved.update { all -> all - server.id } }
        }
    }
    private val viewModel by lazy {
        MovedServerPromptViewModel(FakeSessionRepository(listOf(xiaoming), xiaoming), addresses)
    }

    private val step get() = viewModel.question.value?.step

    @Test
    fun `只问当前服务器的，同意后等新地址连上才算改好`() {
        addresses.moved.value = mapOf("别的服务器" to moved)
        assertNull(viewModel.question.value)
        addresses.moved.value = mapOf(xiaoming.server.id to moved)
        val question = checkNotNull(viewModel.question.value)
        assertEquals(moved, question.address)

        var done = false
        viewModel.follow(question) { done = true }
        assertEquals(MovedServer.Step.CONNECTING, step)
        // 等的时候连按确认键
        viewModel.follow(question) { done = true }
        assertEquals(listOf(moved), followed)

        answer.complete(false)
        assertEquals(MovedServer.Step.FAILED, step)
        assertFalse(done)

        answer = CompletableDeferred(true)
        viewModel.follow(question) { done = true }
        assertTrue(done)
        assertNull(viewModel.question.value)
    }

    @Test
    fun `正在连新地址时反悔，就不再连，下次从头问`() {
        addresses.moved.value = mapOf(xiaoming.server.id to moved)
        val question = checkNotNull(viewModel.question.value)
        var done = false
        viewModel.follow(question) { done = true }
        viewModel.dismiss(question)
        assertNull(viewModel.question.value)

        // 这时才连上
        answer.complete(true)
        assertFalse(done)
        assertEquals(setOf(xiaoming.server.id), addresses.moved.value.keys)
        viewModel.askAgain()
        assertEquals(MovedServer.Step.ASKING, step)
    }

    @Test
    fun `连不上新地址以后又转到了别处，从头问起`() {
        addresses.moved.value = mapOf(xiaoming.server.id to moved)
        answer.complete(false)
        viewModel.follow(checkNotNull(viewModel.question.value)) {}
        assertEquals(MovedServer.Step.FAILED, step)
        addresses.moved.value = mapOf(xiaoming.server.id to moved.copy(to = "https://third.example.com"))
        assertEquals(MovedServer.Step.ASKING, step)
    }

    @Test
    fun `暂不改用的，下次打开 Koi 时再问`() {
        addresses.moved.value = mapOf(xiaoming.server.id to moved)
        viewModel.dismiss(checkNotNull(viewModel.question.value))
        assertNull(viewModel.question.value)
        assertEquals(emptyList<MovedAddress>(), followed)

        viewModel.askAgain()
        assertEquals(MovedServer.Step.ASKING, step)
    }
}
