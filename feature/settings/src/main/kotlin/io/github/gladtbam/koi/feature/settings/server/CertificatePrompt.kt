package io.github.gladtbam.koi.feature.settings.server

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.ServerAddresses
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.data.certificates.certificateAt
import io.github.gladtbam.koi.core.model.ServerCertificate
import io.github.gladtbam.koi.core.model.ServerCertificates
import io.github.gladtbam.koi.core.ui.CertificateDialog
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 登录之后，当前服务器换了证书或者电视不再信任它的证书时，问用户信不信任。信任后可以重新连了时调用 [onTrusted]。 */
@Composable
fun CertificatePrompt(
    suppressed: Boolean,
    onTrusted: () -> Unit,
    viewModel: CertificatePromptViewModel = hiltViewModel(),
) {
    val certificate by viewModel.certificate.collectAsStateWithLifecycle()
    LifecycleStartEffect(viewModel) {
        viewModel.askAgain()
        onStopOrDispose { }
    }
    if (suppressed) return
    certificate?.let {
        CertificateDialog(it, onTrust = { viewModel.trust(it, onTrusted) }, onDismiss = { viewModel.dismiss(it) })
    }
}

@HiltViewModel
class CertificatePromptViewModel @Inject constructor(
    private val sessions: SessionRepository,
    private val addresses: ServerAddresses,
    private val certificates: ServerCertificates,
) : ViewModel() {

    /** 用户没有信任的。后台功能会一直重连，不能每次都问；下次打开 Koi 时再问。 */
    private val dismissed = MutableStateFlow(emptySet<ServerCertificate>())

    val certificate: StateFlow<ServerCertificate?> =
        combine(sessions.activeSession, certificates.rejected, addresses.unusable, dismissed) {
                session,
                rejected,
                unusable,
                dismissed,
            ->
            val server = session?.server ?: return@combine null
            // 有几个地址时，还有别的能用就不问；都用不了时，哪个地址的证书有问题都要问
            val asked = if (server.id in unusable) {
                server.allAddresses
            } else {
                listOf(server.baseUrl).filter { addresses.isChecked(server) }
            }
            asked.firstNotNullOfOrNull { address -> certificateAt(address, rejected.filterValues { it !in dismissed }) }
        }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun askAgain() {
        dismissed.value = emptySet()
    }

    fun dismiss(certificate: ServerCertificate) {
        dismissed.update { it + certificate }
    }

    fun trust(certificate: ServerCertificate, onReady: () -> Unit) {
        certificates.trust(certificate)
        viewModelScope.launch {
            // 有几个地址时马上重新选：刚才因为证书没连上的，现在能用了
            sessions.activeSession.first()?.let { addresses.prepare(it.key, recheck = true) }
            onReady()
        }
    }
}
