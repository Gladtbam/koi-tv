package io.github.gladtbam.koi

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.AccountGate
import io.github.gladtbam.koi.core.data.AccountGateState
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

sealed interface AuthState {
    /** 还没读完保存的会话。 */
    data object Loading : AuthState

    data object LoggedOut : AuthState

    /** 有账号，但还没选谁在看。 */
    data object ChoosingAccount : AuthState

    /** [account] 是当前会话的 key。 */
    data class LoggedIn(val account: String) : AuthState
}

/** 用哪个账号登录决定显示哪组页面：登录、切换账号、退出登录都只改会话，页面跟着切换。 */
@HiltViewModel
class MainViewModel @Inject constructor(gate: AccountGate) : ViewModel() {

    val authState: StateFlow<AuthState> = gate.state
        .map { state ->
            when (state) {
                AccountGateState.SignedOut -> AuthState.LoggedOut
                AccountGateState.Choosing -> AuthState.ChoosingAccount
                is AccountGateState.Entered -> AuthState.LoggedIn(state.account)
            }
        }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, AuthState.Loading)
}
