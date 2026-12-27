package io.github.gladtbam.koi.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.AccountGate
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.model.ItemImage
import io.github.gladtbam.koi.core.model.PinCheck
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** 左侧导航里能换过去的账号。 */
data class SwitchableAccount(
    val key: String,
    /** 用户起的名字，没起过时是服务器上的用户名。 */
    val name: String,
    val serverName: String,
    val avatar: ItemImage?,
    val isActive: Boolean,
    /** 换过去要输入 PIN。 */
    val locked: Boolean,
)

/** 左侧导航最上面的账号和它的面板。换账号只改会话，应用会随之回到新账号的首页。 */
@HiltViewModel
class AccountSwitchViewModel @Inject constructor(
    sessionRepository: SessionRepository,
    private val gate: AccountGate,
) : ViewModel() {

    /** 已保存的账号；只有一个时没有可换的，为空，导航里不显示账号。 */
    val accounts: StateFlow<List<SwitchableAccount>> = combine(
        sessionRepository.sessions,
        sessionRepository.activeSession,
        gate.settings,
    ) { sessions, active, lock ->
        if (sessions.size < 2) return@combine emptyList()
        sessions.map { session ->
            SwitchableAccount(
                key = session.key,
                name = session.displayName,
                serverName = session.server.name,
                avatar = session.avatar,
                isActive = session.key == active?.key,
                locked = session.key in lock.locked,
            )
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun switchTo(key: String) {
        viewModelScope.launch { gate.enter(key) }
    }

    /** 换到有 PIN 的账号；[pin] 不对时返回 false。 */
    suspend fun unlock(key: String, pin: String): PinCheck = gate.enter(key, pin)
}
