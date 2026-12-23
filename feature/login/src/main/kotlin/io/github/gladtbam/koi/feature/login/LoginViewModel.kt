package io.github.gladtbam.koi.feature.login

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.AccountGate
import io.github.gladtbam.koi.core.model.QuickConnectState
import io.github.gladtbam.koi.core.model.ServerAuthenticator
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LoginUiState(
    val quickConnect: QuickConnectUi = QuickConnectUi.Loading,
    val signingIn: Boolean = false,
    val error: ServerError? = null,
    val signedIn: Boolean = false,
    /** 登录成功并保存好的会话的 key。 */
    val savedAccount: String? = null,
)

sealed interface QuickConnectUi {
    data object Loading : QuickConnectUi
    data object Unavailable : QuickConnectUi
    data class Code(val code: String) : QuickConnectUi
    data class Failed(val error: ServerError) : QuickConnectUi
}

/**
 * 登录页同时提供两种方式：进入页面就开始快速连接，用户也可以随时改用密码登录，哪个先成功用哪个。
 *
 * 登录成功后只保存会话，页面跳转由应用根据当前会话决定。
 */
@HiltViewModel(assistedFactory = LoginViewModel.Factory::class)
class LoginViewModel @AssistedInject constructor(
    @Assisted val server: ServerInfo,
    private val authenticator: ServerAuthenticator,
    private val gate: AccountGate,
) : ViewModel() {

    @AssistedFactory
    interface Factory {
        fun create(server: ServerInfo): LoginViewModel
    }

    private val _uiState = MutableStateFlow(LoginUiState())
    val uiState: StateFlow<LoginUiState> = _uiState.asStateFlow()

    private var quickConnectJob: Job? = null
    private var signInJob: Job? = null

    init {
        startQuickConnect()
    }

    fun startQuickConnect() {
        if (_uiState.value.signedIn) return
        quickConnectJob?.cancel()
        quickConnectJob = viewModelScope.launch {
            _uiState.update { it.copy(quickConnect = QuickConnectUi.Loading) }
            if (!authenticator.isQuickConnectEnabled(server)) {
                _uiState.update { it.copy(quickConnect = QuickConnectUi.Unavailable) }
                return@launch
            }
            authenticator.quickConnect(server).collect { state ->
                when (state) {
                    is QuickConnectState.WaitingForApproval ->
                        _uiState.update { it.copy(quickConnect = QuickConnectUi.Code(state.code)) }
                    is QuickConnectState.Authorized -> complete(state.session)?.let { error ->
                        _uiState.update { it.copy(quickConnect = QuickConnectUi.Failed(error)) }
                    }
                    is QuickConnectState.Failed -> _uiState.update {
                        it.copy(
                            quickConnect = if (state.error == ServerError.QUICK_CONNECT_DISABLED) {
                                QuickConnectUi.Unavailable
                            } else {
                                QuickConnectUi.Failed(state.error)
                            },
                        )
                    }
                }
            }
        }
    }

    fun signIn(username: String, password: String) {
        val name = username.trim()
        if (name.isEmpty() || signInJob?.isActive == true || _uiState.value.signedIn) return
        signInJob = viewModelScope.launch {
            _uiState.update { it.copy(signingIn = true, error = null) }
            when (val result = authenticator.authenticateByName(server, name, password)) {
                is ServerResult.Success -> complete(result.value)?.let { error ->
                    _uiState.update { it.copy(signingIn = false, error = error) }
                }
                is ServerResult.Failure -> _uiState.update { it.copy(signingIn = false, error = result.error) }
            }
        }
    }

    /** 存下会话；没存下时返回原因。 */
    private suspend fun complete(session: Session): ServerError? {
        if (_uiState.value.signedIn) return null
        _uiState.update { it.copy(signedIn = true) }
        val saved = gate.trySignIn(session)
        if (saved is ServerResult.Failure) {
            _uiState.update { it.copy(signedIn = false) }
            return saved.error
        }
        _uiState.update { it.copy(savedAccount = session.key) }
        // 另一种方式不用再等了；如果是当前协程自己，保存已经完成，取消没有影响
        quickConnectJob?.cancel()
        signInJob?.cancel()
        return null
    }
}
