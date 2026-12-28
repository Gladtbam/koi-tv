package io.github.gladtbam.koi.feature.login

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.AccountGate
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.data.SettingsLock
import io.github.gladtbam.koi.core.model.ItemImage
import io.github.gladtbam.koi.core.model.PinCheck
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** 选账号页上的一个账号。 */
data class ChooserAccount(
    val key: String,
    /** 用户起的名字，没起过时是服务器上的用户名。 */
    val name: String,
    val serverName: String,
    val avatar: ItemImage?,
    /** 要输入 PIN 才能进。 */
    val locked: Boolean,
    /** 上次用的就是它。 */
    val lastUsed: Boolean,
)

/** 打开 Koi 时选谁在看。选好后应用自己换到首页，这里只管通过关口。 */
@HiltViewModel
class AccountChooserViewModel @Inject constructor(
    sessionRepository: SessionRepository,
    private val gate: AccountGate,
    settingsLock: SettingsLock,
) : ViewModel() {

    /** 添加账号之前要输入设置锁的 PIN。 */
    val settingsLocked: StateFlow<Boolean> = settingsLock.enabled.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /** null 表示还没读到。 */
    val accounts: StateFlow<List<ChooserAccount>?> = combine(
        sessionRepository.sessions,
        sessionRepository.activeSession,
        gate.settings,
    ) { sessions, active, lock ->
        sessions.map {
            ChooserAccount(
                key = it.key,
                name = it.displayName,
                serverName = it.server.name,
                avatar = it.avatar,
                locked = it.key in lock.locked,
                lastUsed = it.key == active?.key,
            )
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun enter(key: String) {
        viewModelScope.launch { gate.enter(key) }
    }

    /** 用 [pin] 进入会话 [key]；不对时返回 false。 */
    suspend fun enter(key: String, pin: String): PinCheck = gate.enter(key, pin)
}
