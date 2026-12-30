package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class OtherAccountsTest {

    private fun session(server: String, user: String) =
        Session(ServerInfo(server, server, "1", ServerType.JELLYFIN, "http://$server"), user, user, "token-$user")

    private val current = session("home", "小明")
    private val sameServer = session("home", "小红")
    private val other = session("nas", "小明")
    private val otherAgain = session("nas", "小红")
    private val locked = session("private", "小明")

    private val unchecked = mutableSetOf<String>()
    private val prepared = mutableListOf<String>()

    private fun accounts(scope: CoroutineScope, vararg sessions: Session) =
        DefaultOtherAccounts(Sessions(sessions.toList()), Gate(setOf(locked.key)), Addresses(), scope)

    @Test
    fun `每台别的服务器一个，不含同一台服务器和有 PIN 的`() = runTest {
        val found = accounts(this, current, sameServer, other, otherAgain, locked).searchable(current).toList()
        assertEquals(listOf(other), found)
        assertEquals(listOf(other.key), prepared)
    }

    @Test
    fun `地址上不是那台服务器时不发出`() = runTest {
        unchecked += "nas"
        assertEquals(emptyList<Session>(), accounts(this, current, other).searchable(current).toList())
    }

    private class Sessions(all: List<Session>) : SessionRepository {
        override val sessions: Flow<List<Session>> = flowOf(all)
        override val activeSession: Flow<Session?> = flowOf(all.first())
        override suspend fun setActive(session: Session) = error("用不到")
        override suspend fun update(key: String, transform: (Session) -> Session) = error("用不到")
        override suspend fun move(key: String, offset: Int) = error("用不到")
        override suspend fun switchTo(key: String) = error("用不到")
        override suspend fun expire(session: Session) = error("用不到")
        override suspend fun remove(key: String, next: String?) = error("用不到")
    }

    private class Gate(locked: Set<String>) : AccountGate {
        override val settings: Flow<AccountLockSettings> = flowOf(AccountLockSettings(locked = locked))
        override val state: Flow<AccountGateState> get() = error("用不到")
        override suspend fun signIn(session: Session) = error("用不到")
        override suspend fun enter(key: String, pin: String?) = error("用不到")
        override suspend fun leave(key: String, next: String?) = error("用不到")
        override suspend fun isOpen(key: String) = error("用不到")
        override suspend fun setPin(key: String, pin: String) = error("用不到")
        override suspend fun clearPin(key: String, pin: String) = error("用不到")
        override suspend fun setAskOnStart(enabled: Boolean) = error("用不到")
        override fun setForeground(visible: Boolean) = error("用不到")
    }

    private inner class Addresses : ServerAddresses {
        override fun start(scope: CoroutineScope) = error("用不到")
        override fun setForeground(visible: Boolean) = error("用不到")
        override suspend fun prepare(key: String, recheck: Boolean) {
            prepared += key
        }
        override suspend fun add(server: ServerInfo, address: String) = error("用不到")
        override suspend fun update(server: ServerInfo, transform: (List<String>) -> List<String>) = error("用不到")
        override val checks: Flow<Any> = flowOf(Unit)
        override fun isChecked(server: ServerInfo) = error("用不到")
        override suspend fun answers(server: ServerInfo) = error("用不到")
        override suspend fun confirm(server: ServerInfo) = server.id !in unchecked
        override val unusable: StateFlow<Set<String>> = MutableStateFlow(emptySet())
        override val moved: StateFlow<Map<String, MovedAddress>> = MutableStateFlow(emptyMap())
        override suspend fun follow(server: ServerInfo, moved: MovedAddress) = error("用不到")
    }
}
