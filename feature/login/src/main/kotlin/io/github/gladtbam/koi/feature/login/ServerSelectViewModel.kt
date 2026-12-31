package io.github.gladtbam.koi.feature.login

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.EncryptedDns
import io.github.gladtbam.koi.core.data.LoginHeaders
import io.github.gladtbam.koi.core.data.LoginProxy
import io.github.gladtbam.koi.core.data.network.LocalNetworkAccess
import io.github.gladtbam.koi.core.model.DiscoveredServer
import io.github.gladtbam.koi.core.model.ServerAuthenticator
import io.github.gladtbam.koi.core.model.ServerCertificate
import io.github.gladtbam.koi.core.model.ServerCertificates
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.isOnAnotherHost
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ServerSelectUiState(
    val discovered: List<DiscoveredServer> = emptyList(),
    val searching: Boolean = false,
    /** 用户没有允许 Koi 连接局域网，没有去找。 */
    val localNetworkBlocked: Boolean = false,
    val connecting: Boolean = false,
    val error: ServerError? = null,
    /** 电视验证不了服务器的证书，正在问用户信不信任。 */
    val untrusted: ServerCertificate? = null,
    /** 连上的是电视上已有的服务器，地址却没有用过，也不是用户填的，正在问要不要添加。 */
    val newAddress: ServerInfo? = null,
    /** [newAddress] 不是局域网里的设备报来的，是填的地址转到的。 */
    val redirected: Boolean = false,
    /** 连接成功的服务器。界面跳转到登录页后调用 [ServerSelectViewModel.onConnectedHandled] 清掉。 */
    val connectedServer: ServerInfo? = null,
)

@HiltViewModel
class ServerSelectViewModel @Inject constructor(
    private val authenticator: ServerAuthenticator,
    private val certificates: ServerCertificates,
    private val headers: LoginHeaders,
    proxy: LoginProxy,
    dns: EncryptedDns,
    private val localNetwork: LocalNetworkAccess,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ServerSelectUiState())
    val uiState: StateFlow<ServerSelectUiState> = _uiState.asStateFlow()

    private var discoveryJob: Job? = null
    private var connectJob: Job? = null
    private var retry: () -> Unit = {}

    /** 给手动输入的地址填的请求头的名称。 */
    val headerNames: StateFlow<List<String>> = headers.names

    /** 给手动输入的地址填了代理。 */
    val usesProxy: StateFlow<Boolean> =
        proxy.proxy.map { it != null }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val usesDns: StateFlow<Boolean> =
        dns.address.map { it != null }.stateIn(viewModelScope, SharingStarted.Eagerly, dns.address.value != null)

    init {
        // 刚在提示里选过“以后再说”时不接着问
        discover(askAgain = false)
    }

    fun discover() = discover(askAgain = true)

    private fun discover(askAgain: Boolean) {
        if (discoveryJob?.isActive == true) return
        _uiState.update { it.copy(discovered = emptyList(), searching = true, localNetworkBlocked = false) }
        discoveryJob = viewModelScope.launch {
            if (!localNetwork.request(again = askAgain)) {
                _uiState.update { it.copy(searching = false, localNetworkBlocked = true) }
                return@launch
            }
            authenticator.discoverLocalServers()
                // 自动发现失败不影响手动输入地址，直接当作没找到
                .catch { }
                .onCompletion { _uiState.update { it.copy(searching = false) } }
                .collect { server ->
                    _uiState.update { state ->
                        // 同一个 ID 可能有别的设备冒充，地址不一样的都列出来
                        if (state.discovered.any { it.id == server.id && it.address == server.address }) {
                            state
                        } else {
                            state.copy(discovered = state.discovered + server)
                        }
                    }
                }
        }
    }

    /** 连接手动输入的 [address]，带上填的请求头，走填的代理。 */
    fun connect(address: String) {
        val trimmed = address.trim()
        if (trimmed.isEmpty() || connectJob?.isActive == true) return
        retry = { connect(trimmed) }
        connectTo(headers.connectTo(trimmed))
    }

    /**
     * 改用手机登录，返回手机表单里先填好的地址：手动输入的 [address]，填的请求头也给它用；没有输入时是局域网里找到的
     * 第一台，同 [connect]，请求头不发给它；都没有时为空。
     */
    fun phoneLoginAddress(address: String): String {
        val trimmed = address.trim()
        if (trimmed.isNotEmpty()) return headers.connectTo(trimmed)
        headers.connectWithout()
        return _uiState.value.discovered.firstOrNull()?.address.orEmpty()
    }

    /** 连接在局域网里发现的服务器。请求头和代理是给手动输入的地址填的，它不用。 */
    fun connect(server: DiscoveredServer) {
        if (connectJob?.isActive == true) return
        retry = { connect(server) }
        headers.connectWithout()
        connectTo(server.address, found = true)
    }

    /** [found]：地址是局域网里的设备报来的，不是用户填的，见 [LoginHeaders.isNewAddress]。填的地址转到了别的主机时也要问。 */
    private fun connectTo(address: String, found: Boolean = false) {
        connectJob = viewModelScope.launch {
            _uiState.update { it.copy(connecting = true, error = null, untrusted = null, newAddress = null) }
            certificates.forgetRejected(address)
            localNetwork.request(address)
            when (val result = authenticator.connect(address)) {
                is ServerResult.Success -> {
                    val server = result.value
                    headers.connected(server)
                    _uiState.update {
                        val redirected = !found && isOnAnotherHost(address, server.baseUrl)
                        if ((found || redirected) && headers.isNewAddress(server)) {
                            it.copy(connecting = false, newAddress = server, redirected = redirected)
                        } else {
                            it.copy(connecting = false, connectedServer = server)
                        }
                    }
                }
                is ServerResult.Failure ->
                    _uiState.update {
                        it.copy(connecting = false, error = result.error, untrusted = certificates.rejectedAt(address))
                    }
            }
        }
    }

    /** 信任正在问的证书，再连一次。 */
    fun trustCertificate() {
        certificates.trust(_uiState.value.untrusted ?: return)
        retry()
    }

    fun rejectCertificate() {
        _uiState.update { it.copy(untrusted = null) }
    }

    /** 添加正在问的地址，接着去登录。 */
    fun addAddress() = _uiState.update { it.copy(newAddress = null, connectedServer = it.newAddress) }

    fun rejectAddress() = _uiState.update { it.copy(newAddress = null) }

    fun onConnectedHandled() {
        _uiState.update { it.copy(connectedServer = null) }
    }

    /** 其他登录页都从这一页打开，它关掉就是离开了登录流程。 */
    override fun onCleared() = headers.clear()
}
