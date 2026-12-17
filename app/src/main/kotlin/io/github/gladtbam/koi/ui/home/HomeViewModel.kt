package io.github.gladtbam.koi.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.model.ServerAuthenticator
import io.github.gladtbam.koi.core.model.Session
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class HomeUiState(
    val session: Session? = null,
    val loggingOut: Boolean = false,
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val sessionRepository: SessionRepository,
    private val authenticator: ServerAuthenticator,
) : ViewModel() {

    private val loggingOut = MutableStateFlow(false)

    val uiState: StateFlow<HomeUiState> = combine(sessionRepository.activeSession, loggingOut, ::HomeUiState)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())

    fun logout() {
        if (loggingOut.value) return
        loggingOut.value = true
        viewModelScope.launch {
            // 先通知服务器再删本地会话：会话一删，这个页面马上关闭，协程也随之取消
            sessionRepository.activeSession.first()?.let { authenticator.logout(it) }
            sessionRepository.clearActive()
        }
    }
}
