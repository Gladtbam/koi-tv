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

enum class AuthState {
    /** 还没读完保存的会话。 */
    LOADING,
    LOGGED_OUT,
    LOGGED_IN,
}

/** 是否已登录决定显示哪组页面：登录、退出登录都只改会话，页面跟着切换。 */
@HiltViewModel
class MainViewModel @Inject constructor(sessionRepository: SessionRepository) : ViewModel() {

    val authState: StateFlow<AuthState> = sessionRepository.activeSession
        .map { session -> if (session == null) AuthState.LOGGED_OUT else AuthState.LOGGED_IN }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, AuthState.LOADING)
}
