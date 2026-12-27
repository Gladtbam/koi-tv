package io.github.gladtbam.koi.feature.settings.account

import io.github.gladtbam.koi.core.testing.FakeSessionRepository
import io.github.gladtbam.koi.core.testing.MainDispatcherRule
import io.github.gladtbam.koi.core.testing.testSession
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class AccountNamesViewModelTest {

    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val other = testSession.copy(userId = "user-2", userName = "小红")
    private lateinit var viewModel: AccountNamesViewModel

    @Before
    fun setUp() {
        viewModel = AccountNamesViewModel(FakeSessionRepository(listOf(testSession, other), testSession))
    }

    private fun names() = viewModel.accounts.value.map { it.name }

    @Test
    fun `起的名字去掉两头的空格，太长的截断，空的和用户名一样的恢复用户名`() {
        viewModel.rename(other.key, "  爸妈 ")
        assertEquals(listOf(testSession.userName, "爸妈"), names())
        assertEquals(listOf(false, true), viewModel.accounts.value.map { it.renamed })

        viewModel.rename(other.key, "很".repeat(50))
        assertEquals(AccountNamesViewModel.MAX_LENGTH, names().last().length)

        // 正好在一个表情中间断开时，整个去掉
        viewModel.rename(other.key, "很".repeat(AccountNamesViewModel.MAX_LENGTH - 1) + "🐟")
        assertEquals("很".repeat(AccountNamesViewModel.MAX_LENGTH - 1), names().last())

        viewModel.rename(other.key, " 小红 ")
        assertEquals(false, viewModel.accounts.value.last().renamed)
        viewModel.rename(other.key, "爸妈")
        viewModel.restore(other.key)
        assertEquals("小红", names().last())
    }

    @Test
    fun `移动后按新的顺序列出，在头上的不能再往前`() {
        viewModel.move(other.key, -1)
        assertEquals(listOf("小红", testSession.userName), names())
        viewModel.move(other.key, -1)
        assertEquals(listOf("小红", testSession.userName), names())
    }

    @Test
    fun `能做的事不随位置变，免得连着按时换成了别的`() {
        val moves = listOf(AccountNameAction.RENAME, AccountNameAction.MOVE_UP, AccountNameAction.MOVE_DOWN)
        viewModel.accounts.value.forEach { assertEquals(moves, it.actions(2)) }
        val only = viewModel.accounts.value.first()
        assertEquals(listOf(AccountNameAction.RENAME), only.actions(1))
        assertEquals(moves + AccountNameAction.RESTORE, only.copy(renamed = true).actions(2))
    }
}
