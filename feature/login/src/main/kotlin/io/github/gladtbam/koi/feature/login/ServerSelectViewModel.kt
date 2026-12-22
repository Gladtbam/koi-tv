package io.github.gladtbam.koi.feature.login

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.model.DiscoveredServer
import io.github.gladtbam.koi.core.model.ServerAuthenticator
import io.github.gladtbam.koi.core.model.ServerCertificate
import io.github.gladtbam.koi.core.model.ServerCertificates
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerResult
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ServerSelectUiState(
    val discovered: List<DiscoveredServer> = emptyList(),
    val searching: Boolean = false,
    val connecting: Boolean = false,
    val error: ServerError? = null,
    /** 电视验证不了服务器的证书，正在问用户信不信任。 */
    val untrusted: ServerCertificate? = null,
    /** 连接成功的服务器。界面跳转到登录页后调用 [ServerSelectViewModel.onConnectedHandled] 清掉。 */
    val connectedServer: ServerInfo? = null,
)

@HiltViewModel
class ServerSelectViewModel @Inject constructor(
    private val authenticator: ServerAuthenticator,
    private val certificates: ServerCertificates,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ServerSelectUiState())
    val uiState: StateFlow<ServerSelectUiState> = _uiState.asStateFlow()

    private var discoveryJob: Job? = null
    private var connectJob: Job? = null
    private var lastAddress = ""

    init {
        discover()
    }

    fun discover() {
        if (discoveryJob?.isActive == true) return
        _uiState.update { it.copy(discovered = emptyList(), searching = true) }
        discoveryJob = viewModelScope.launch {
            authenticator.discoverLocalServers()
                // 自动发现失败不影响手动输入地址，直接当作没找到
                .catch { }
                .onCompletion { _uiState.update { it.copy(searching = false) } }
                .collect { server ->
                    _uiState.update { state ->
                        if (state.discovered.any { it.id == server.id }) {
                            state
                        } else {
                            state.copy(discovered = state.discovered + server)
                        }
                    }
                }
        }
    }

    fun connect(address: String) {
        val trimmed = address.trim()
        if (trimmed.isEmpty() || connectJob?.isActive == true) return
        lastAddress = trimmed
        connectJob = viewModelScope.launch {
            _uiState.update { it.copy(connecting = true, error = null, untrusted = null) }
            certificates.forgetRejected(trimmed)
            when (val result = authenticator.connect(trimmed)) {
                is ServerResult.Success ->
                    _uiState.update { it.copy(connecting = false, connectedServer = result.value) }
                is ServerResult.Failure ->
                    _uiState.update {
                        it.copy(connecting = false, error = result.error, untrusted = certificates.rejectedAt(trimmed))
                    }
            }
        }
    }

    /** 信任正在问的证书，再连一次。 */
    fun trustCertificate() {
        certificates.trust(_uiState.value.untrusted ?: return)
        connect(lastAddress)
    }

    fun rejectCertificate() {
        _uiState.update { it.copy(untrusted = null) }
    }

    fun onConnectedHandled() {
        _uiState.update { it.copy(connectedServer = null) }
    }
}
