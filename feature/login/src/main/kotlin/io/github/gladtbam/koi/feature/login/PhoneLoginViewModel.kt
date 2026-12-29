package io.github.gladtbam.koi.feature.login

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.AccountGate
import io.github.gladtbam.koi.core.data.LoginHeaders
import io.github.gladtbam.koi.core.data.lan.LanPageController
import io.github.gladtbam.koi.core.data.lan.LanPageState
import io.github.gladtbam.koi.core.data.login.PhoneLoginForm
import io.github.gladtbam.koi.core.data.login.PhoneLoginResult
import io.github.gladtbam.koi.core.data.login.PhoneLoginServer
import io.github.gladtbam.koi.core.data.network.LocalNetworkAccess
import io.github.gladtbam.koi.core.model.ServerAuthenticator
import io.github.gladtbam.koi.core.model.ServerCertificate
import io.github.gladtbam.koi.core.model.ServerCertificates
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.isSameServer
import io.github.gladtbam.koi.core.model.serverUrl
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class PhoneLoginUiState(
    /** 手机已经提交，正在用这个用户名登录。 */
    val signingIn: String? = null,
    val error: ServerError? = null,
    /** 电视验证不了服务器的证书，正在问用户信不信任。 */
    val untrusted: ServerCertificate? = null,
    /** 刚信任了证书，等手机重新提交。 */
    val trusted: Boolean = false,
    /** 电视上保存过这台服务器，但没有用过手机提交的地址，正在问要不要添加。 */
    val newAddress: ServerInfo? = null,
    /** 登录成功并保存好的会话的 key。 */
    val savedAccount: String? = null,
)

/** 用手机登录：页面显示时在局域网里开着登录表单，手机提交后在这里连接服务器并登录。 */
@HiltViewModel(assistedFactory = PhoneLoginViewModel.Factory::class)
class PhoneLoginViewModel @AssistedInject constructor(
    @Assisted address: String,
    server: PhoneLoginServer,
    private val authenticator: ServerAuthenticator,
    private val certificates: ServerCertificates,
    private val gate: AccountGate,
    private val headers: LoginHeaders,
    localNetwork: LocalNetworkAccess,
) : ViewModel() {

    @AssistedFactory
    interface Factory {
        /** [address] 是手机表单里先填好的服务器地址，不知道时为空。 */
        fun create(address: String): PhoneLoginViewModel
    }

    /** 填好的请求头是给哪个地址填的；没有填，或者是给别的服务器填的时为空。 */
    @Volatile
    private var headersAddress = if (headers.isFor(address)) address else ""

    /** 已经登录、等着在电视上确认地址的会话。 */
    private var unconfirmed: Session? = null

    private val lanPage = LanPageController(server, localNetwork, viewModelScope)
    val page: StateFlow<LanPageState> = lanPage.state

    private val _uiState = MutableStateFlow(PhoneLoginUiState())
    val uiState: StateFlow<PhoneLoginUiState> = _uiState.asStateFlow()

    init {
        server.address = address
        server.signIn = ::signIn
        server.headerNames = { if (headersAddress.isEmpty()) emptyList() else headers.names.value }
    }

    fun start() = lanPage.start()

    fun stop() = lanPage.stop()

    /** 信任正在问的证书。密码没有留着，要手机重新提交。 */
    fun trustCertificate() {
        certificates.trust(_uiState.value.untrusted ?: return)
        _uiState.update { it.copy(untrusted = null, trusted = true) }
    }

    fun rejectCertificate() {
        _uiState.update { it.copy(untrusted = null) }
    }

    /** 添加正在问的地址，接着登录。 */
    fun addAddress() {
        val session = unconfirmed ?: return
        unconfirmed = null
        _uiState.value = PhoneLoginUiState(signingIn = session.userName)
        viewModelScope.launch {
            val outcome = save(session) {}
            _uiState.update { it.copy(signingIn = null, error = (outcome as? PhoneLoginResult.Failed)?.error) }
        }
    }

    fun rejectAddress() {
        unconfirmed = null
        _uiState.update { it.copy(newAddress = null) }
    }

    override fun onCleared() = lanPage.stop()

    /** 在处理网页请求的线程上调用，等登录有了结果才返回，手机上接着显示它。离开页面时取消。 */
    internal suspend fun signIn(form: PhoneLoginForm): PhoneLoginResult {
        val result = CompletableDeferred<PhoneLoginResult>()
        viewModelScope.launch {
            unconfirmed = null
            _uiState.value = PhoneLoginUiState(signingIn = form.username)
            val address = prepareHeaders(form)
            val outcome = login(form, address) { result.complete(it) }
            _uiState.update {
                it.copy(
                    signingIn = null,
                    error = (outcome as? PhoneLoginResult.Failed)?.error,
                    untrusted = if (outcome == PhoneLoginResult.AskingCertificate) {
                        certificates.rejectedAt(address)
                    } else {
                        null
                    },
                    newAddress = unconfirmed?.server,
                )
            }
            result.complete(outcome)
        }.invokeOnCompletion { result.complete(PhoneLoginResult.Closed) }
        return result.await()
    }

    /**
     * 手机上没填请求头时，沿用在电视上或者上次提交时填的，但只在地址没变时：局域网里谁都能打开这个网页，
     * 不能让人提交一个别的地址，就把请求头发到那里去。返回实际要连的地址。
     */
    private fun prepareHeaders(form: PhoneLoginForm): String {
        if (form.headers.isNotEmpty()) {
            headers.replace(form.headers)
            headersAddress = form.address
        }
        val from = serverUrl(headersAddress)
        val to = serverUrl(form.address)
        // 顺序不能反：给 https 填的不能发到 http 上去
        if (from != null && to != null && isSameServer(from, to)) return headers.connectTo(form.address)
        headers.connectWithout(form.address)
        return form.address
    }

    private suspend fun login(
        form: PhoneLoginForm,
        address: String,
        onSaved: (PhoneLoginResult) -> Unit,
    ): PhoneLoginResult {
        certificates.forgetRejected(address)
        val server = when (val connected = authenticator.connect(address)) {
            is ServerResult.Success -> connected.value.also(headers::connected)
            is ServerResult.Failure -> return if (certificates.rejectedAt(address) != null) {
                PhoneLoginResult.AskingCertificate
            } else {
                PhoneLoginResult.Failed(connected.error)
            }
        }
        return when (val signedIn = authenticator.authenticateByName(server, form.username, form.password)) {
            is ServerResult.Failure -> PhoneLoginResult.Failed(signedIn.error)
            is ServerResult.Success -> {
                val session = signedIn.value
                if (headers.isNewAddress(session.server)) {
                    // 局域网里谁都能提交，站在电视前的人点头才算
                    unconfirmed = session
                    PhoneLoginResult.AskingAddress
                } else {
                    save(session, onSaved)
                }
            }
        }
    }

    /** 会话一存好应用就切到首页，这个 ViewModel 随之清除：存的过程不能取消，存好马上告诉手机。 */
    private suspend fun save(session: Session, onSaved: (PhoneLoginResult) -> Unit): PhoneLoginResult =
        withContext(NonCancellable) {
            when (val saved = gate.trySignIn(session)) {
                is ServerResult.Failure -> PhoneLoginResult.Failed(saved.error)
                is ServerResult.Success -> PhoneLoginResult.SignedIn(session.userName, session.server.name)
                    .also { success ->
                        onSaved(success)
                        _uiState.update { it.copy(savedAccount = session.key) }
                    }
            }
        }
}
