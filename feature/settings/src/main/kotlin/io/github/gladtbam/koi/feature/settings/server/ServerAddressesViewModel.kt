package io.github.gladtbam.koi.feature.settings.server

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.AddAddressResult
import io.github.gladtbam.koi.core.data.ServerAddresses
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.model.ServerCertificates
import io.github.gladtbam.koi.core.model.ServerInfo
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ServerAddressesUiState(
    val serverName: String = "",
    /** 按尝试的先后。 */
    val addresses: List<String> = emptyList(),
    /** 正在用的那一个。 */
    val current: String? = null,
    val adding: Boolean = false,
    /** 上一次添加的结果；还没添加过或者正在添加时为 null。 */
    val result: AddAddressResult? = null,
)

/** 对一个地址能做的操作。 */
enum class AddressAction { MOVE_UP, MOVE_DOWN, REMOVE }

/** 设置里的“服务器地址”：当前账号所在服务器的几个地址，打开 Koi 时按这里的顺序试。 */
@HiltViewModel
class ServerAddressesViewModel @Inject constructor(
    private val sessionRepository: SessionRepository,
    private val serverAddresses: ServerAddresses,
    private val certificates: ServerCertificates,
) : ViewModel() {

    private val adding = MutableStateFlow(false)
    private val result = MutableStateFlow<AddAddressResult?>(null)
    private var lastAddress = ""

    val uiState: StateFlow<ServerAddressesUiState> =
        combine(sessionRepository.activeSession, adding, result) { session, adding, result ->
            val server = session?.server ?: return@combine ServerAddressesUiState()
            ServerAddressesUiState(server.name, server.allAddresses, server.baseUrl, adding, result)
        }.stateIn(viewModelScope, SharingStarted.Eagerly, ServerAddressesUiState())

    /** 连一下 [address]，是这台服务器时加到最后。 */
    fun add(address: String) {
        if (adding.value || address.isBlank()) return
        lastAddress = address
        adding.value = true
        result.value = null
        viewModelScope.launch {
            result.value = server()?.let { serverAddresses.add(it, address) }
            adding.value = false
        }
    }

    /** 信任上次添加时没通过验证的证书，再添加一次。 */
    fun trustCertificate() {
        certificates.trust((result.value as? AddAddressResult.Failed)?.certificate ?: return)
        add(lastAddress)
    }

    /** 不信任，只留下出错的原因。 */
    fun rejectCertificate() {
        result.update { (it as? AddAddressResult.Failed)?.copy(certificate = null) ?: it }
    }

    /** 上次添加时连不上，用户仍要添加。 */
    fun addUnverified() {
        val address = (result.value as? AddAddressResult.Failed)?.unverifiedAddress ?: return
        viewModelScope.launch {
            val server = server() ?: return@launch
            result.value = AddAddressResult.Added
            serverAddresses.update(server) { it + address }
        }
    }

    fun onAction(address: String, action: AddressAction) {
        viewModelScope.launch {
            val server = server() ?: return@launch
            if (server.allAddresses.after(address, action) != server.allAddresses) {
                serverAddresses.update(server) { it.after(address, action) }
            }
        }
    }

    private suspend fun server(): ServerInfo? = sessionRepository.activeSession.first()?.server
}

/** [address] 现在能做的操作：最上面的不能上移，最下面的不能下移，只剩一个时不能删。 */
internal fun List<String>.actionsFor(address: String): List<AddressAction> = AddressAction.entries.filter { after(address, it) != this }

internal fun List<String>.after(address: String, action: AddressAction): List<String> {
    val index = indexOf(address)
    if (index < 0) return this
    return when (action) {
        AddressAction.MOVE_UP -> if (index == 0) this else moved(index, index - 1)
        AddressAction.MOVE_DOWN -> if (index == lastIndex) this else moved(index, index + 1)
        AddressAction.REMOVE -> if (size == 1) this else this - address
    }
}

private fun List<String>.moved(from: Int, to: Int): List<String> = toMutableList().apply { add(to, removeAt(from)) }
