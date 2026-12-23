package io.github.gladtbam.koi.feature.login

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.AccountGate
import io.github.gladtbam.koi.core.data.lan.LanPageController
import io.github.gladtbam.koi.core.data.lan.LanPageState
import io.github.gladtbam.koi.core.data.login.PhoneLoginForm
import io.github.gladtbam.koi.core.data.login.PhoneLoginResult
import io.github.gladtbam.koi.core.data.login.PhoneLoginServer
import io.github.gladtbam.koi.core.model.ServerAuthenticator
import io.github.gladtbam.koi.core.model.ServerCertificate
import io.github.gladtbam.koi.core.model.ServerCertificates
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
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
) : ViewModel() {

    @AssistedFactory
    interface Factory {
        /** [address] 是手机表单里先填好的服务器地址，不知道时为空。 */
        fun create(address: String): PhoneLoginViewModel
    }

    private val lanPage = LanPageController(server, viewModelScope)
    val page: StateFlow<LanPageState> = lanPage.state

    private val _uiState = MutableStateFlow(PhoneLoginUiState())
    val uiState: StateFlow<PhoneLoginUiState> = _uiState.asStateFlow()

    init {
        server.address = address
        server.signIn = ::signIn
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

    override fun onCleared() = lanPage.stop()

    /** 在处理网页请求的线程上调用，等登录有了结果才返回，手机上接着显示它。离开页面时取消。 */
    internal suspend fun signIn(form: PhoneLoginForm): PhoneLoginResult {
        val result = CompletableDeferred<PhoneLoginResult>()
        viewModelScope.launch {
            _uiState.value = PhoneLoginUiState(signingIn = form.username)
            val outcome = login(form) { result.complete(it) }
            _uiState.update {
                it.copy(
                    signingIn = null,
                    error = (outcome as? PhoneLoginResult.Failed)?.error,
                    untrusted = if (outcome == PhoneLoginResult.AskingCertificate) certificates.rejectedAt(form.address) else null,
                )
            }
            result.complete(outcome)
        }.invokeOnCompletion { result.complete(PhoneLoginResult.Closed) }
        return result.await()
    }

    private suspend fun login(form: PhoneLoginForm, onSaved: (PhoneLoginResult) -> Unit): PhoneLoginResult {
        certificates.forgetRejected(form.address)
        val server = when (val connected = authenticator.connect(form.address)) {
            is ServerResult.Success -> connected.value
            is ServerResult.Failure -> return if (certificates.rejectedAt(form.address) != null) {
                PhoneLoginResult.AskingCertificate
            } else {
                PhoneLoginResult.Failed(connected.error)
            }
        }
        return when (val signedIn = authenticator.authenticateByName(server, form.username, form.password)) {
            is ServerResult.Failure -> PhoneLoginResult.Failed(signedIn.error)
            is ServerResult.Success -> {
                val session = signedIn.value
                // 会话一存好应用就切到首页，这个 ViewModel 随之清除：存的过程不能取消，存好马上告诉手机
                withContext(NonCancellable) {
                    when (val saved = gate.trySignIn(session)) {
                        is ServerResult.Failure -> PhoneLoginResult.Failed(saved.error)
                        is ServerResult.Success -> PhoneLoginResult.SignedIn(session.userName, server.name).also { success ->
                            onSaved(success)
                            _uiState.update { it.copy(savedAccount = session.key) }
                        }
                    }
                }
            }
        }
    }
}
