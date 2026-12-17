package io.github.gladtbam.koi

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.SessionRepository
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

    /** [account] 是当前会话的 key。 */
    data class LoggedIn(val account: String) : AuthState
}

/** 用哪个账号登录决定显示哪组页面：登录、切换账号、退出登录都只改会话，页面跟着切换。 */
@HiltViewModel
class MainViewModel @Inject constructor(sessionRepository: SessionRepository) : ViewModel() {

    val authState: StateFlow<AuthState> = sessionRepository.activeSession
        .map { session -> if (session == null) AuthState.LoggedOut else AuthState.LoggedIn(session.key) }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, AuthState.Loading)
}
