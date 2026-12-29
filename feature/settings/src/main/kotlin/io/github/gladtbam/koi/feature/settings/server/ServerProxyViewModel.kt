package io.github.gladtbam.koi.feature.settings.server

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.ServerProxies
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.data.network.LocalNetworkAccess
import io.github.gladtbam.koi.core.model.ServerAuthenticator
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.ServerRoutes
import io.github.gladtbam.koi.core.model.serverUrl
import io.github.gladtbam.koi.core.ui.ProxyEdit
import io.github.gladtbam.koi.core.ui.ProxyInput
import io.github.gladtbam.koi.core.ui.ProxyUiState
import io.github.gladtbam.koi.core.ui.toSaved
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** 设置里的“代理”：当前账号所在服务器的。保存后马上通过它连一次服务器，告诉用户能不能用。 */
@HiltViewModel
class ServerProxyViewModel @Inject constructor(
    private val sessions: SessionRepository,
    private val proxies: ServerProxies,
    private val routes: ServerRoutes,
    private val authenticator: ServerAuthenticator,
    private val localNetwork: LocalNetworkAccess,
) : ViewModel() {

    private val result = MutableStateFlow<ProxyEdit?>(null)
    private var job: Job? = null

    @OptIn(ExperimentalCoroutinesApi::class)
    private val saved = sessions.activeSession.map { it?.server?.id }.distinctUntilChanged()
        .flatMapLatest { serverId -> if (serverId == null) flowOf(null) else proxies.proxy(serverId) }

    val uiState: StateFlow<ProxyUiState> =
        combine(saved, result) { proxy, result -> ProxyUiState(proxy?.toSaved(), loaded = true, result) }
            .stateIn(viewModelScope, SharingStarted.Eagerly, ProxyUiState())

    val serverName: StateFlow<String> = sessions.activeSession.map { it?.server?.name.orEmpty() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, "")

    fun save(input: ProxyInput) = replaceJob {
        val server = sessions.activeSession.first()?.server ?: return@replaceJob
        val proxy = input.toProxy(proxies.proxy(server.id).first())
        if (proxy == null) {
            show(ProxyEdit.Kind.INVALID)
            return@replaceJob
        }
        proxies.setProxy(server.id, proxy)
        show(ProxyEdit.Kind.TESTING)
        val address = server.proxiedAddress()
        localNetwork.request(address)
        show(
            if (authenticator.connect(address) is ServerResult.Success) {
                ProxyEdit.Kind.CONNECTED
            } else {
                ProxyEdit.Kind.UNREACHABLE
            },
        )
    }

    fun remove() = replaceJob {
        proxies.setProxy(sessions.activeSession.first()?.server?.id ?: return@replaceJob, null)
        show(ProxyEdit.Kind.REMOVED)
    }

    /** 现在用着的可能是不走代理的局域网地址，试要走代理的那个。 */
    private fun ServerInfo.proxiedAddress(): String =
        (listOf(baseUrl) + allAddresses).firstOrNull { address -> serverUrl(address)?.let(routes::proxyFor) != null }
            ?: baseUrl

    private fun show(kind: ProxyEdit.Kind) {
        result.value = ProxyEdit(kind)
    }

    /** 还在试上一次保存的时，又改了就不用再试了。 */
    private fun replaceJob(block: suspend () -> Unit) {
        val previous = job
        job = viewModelScope.launch {
            previous?.cancel()
            previous?.join()
            block()
        }
    }
}
