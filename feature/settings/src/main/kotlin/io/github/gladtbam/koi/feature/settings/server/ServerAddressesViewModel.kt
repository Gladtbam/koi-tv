package io.github.gladtbam.koi.feature.settings.server

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.AddAddressResult
import io.github.gladtbam.koi.core.data.AddressSpeed
import io.github.gladtbam.koi.core.data.AddressSpeeds
import io.github.gladtbam.koi.core.data.ServerAddresses
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.model.ServerCertificates
import io.github.gladtbam.koi.core.model.ServerInfo
import javax.inject.Inject
import kotlinx.coroutines.Job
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
    /** 自动用最快的，不按顺序。 */
    val automatic: Boolean = false,
    /** 各个地址测速的进展；这次打开页面后还没测过的不在里面。 */
    val speeds: Map<String, AddressSpeed> = emptyMap(),
    val testing: Boolean = false,
    val adding: Boolean = false,
    /** 上一次添加的结果；还没添加过或者正在添加时为 null。 */
    val result: AddAddressResult? = null,
) {
    /** 只有一个地址时没有可比的，也没有可调的。 */
    val hasSeveral: Boolean get() = addresses.size > 1
}

/** 对一个地址能做的操作。 */
enum class AddressAction { USE_FIRST, MOVE_UP, MOVE_DOWN, REMOVE }

/** 设置里的“服务器地址”：当前账号所在服务器的几个地址，打开 Koi 时按这里的顺序试，或者自动用最快的。 */
@HiltViewModel
class ServerAddressesViewModel @Inject constructor(
    private val sessionRepository: SessionRepository,
    private val serverAddresses: ServerAddresses,
    private val certificates: ServerCertificates,
    private val addressSpeeds: AddressSpeeds,
) : ViewModel() {

    private val adding = MutableStateFlow(false)
    private val result = MutableStateFlow<AddAddressResult?>(null)
    private var lastAddress = ""

    private data class SpeedTest(val running: Boolean = false, val speeds: Map<String, AddressSpeed> = emptyMap())

    private val speedTest = MutableStateFlow(SpeedTest())
    private var testJob: Job? = null

    val uiState: StateFlow<ServerAddressesUiState> =
        combine(sessionRepository.activeSession, speedTest, adding, result) { session, test, adding, result ->
            val server = session?.server ?: return@combine ServerAddressesUiState()
            ServerAddressesUiState(
                serverName = server.name,
                addresses = server.allAddresses,
                current = server.baseUrl,
                automatic = server.fastestAddress,
                speeds = test.speeds,
                testing = test.running,
                adding = adding,
                result = result,
            )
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

    /** 上次添加时连不上，或者被转到了别处，用户仍要添加。 */
    fun addUnverified() {
        val address = result.value?.canAddAnyway ?: return
        viewModelScope.launch {
            val server = server() ?: return@launch
            result.value = AddAddressResult.Added
            serverAddresses.update(server) { it + address }
        }
    }

    /** 一个一个测。正在测时不重复开始。 */
    fun testSpeeds() {
        if (testJob?.isActive == true) return
        testJob = viewModelScope.launch {
            speedTest.value = SpeedTest(running = true)
            addressSpeeds.test().collect { speeds -> speedTest.update { it.copy(speeds = speeds) } }
            speedTest.update { it.copy(running = false) }
        }
    }

    /** 打开后马上测一次，测完就换成最快的。 */
    fun setAutomatic(enabled: Boolean) {
        viewModelScope.launch {
            addressSpeeds.setAutomatic(server() ?: return@launch, enabled)
            if (enabled) testSpeeds()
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

/**
 * [address] 现在能做的操作：最上面的不能上移，最下面的不能下移，只剩一个时不能删；结果一样的只列前一个。
 * [automatic] 时顺序不起作用，只能删。
 */
internal fun List<String>.actionsFor(address: String, automatic: Boolean): List<AddressAction> = AddressAction.entries
    .filter { !automatic || it == AddressAction.REMOVE }
    .filter { after(address, it) != this }
    .distinctBy { after(address, it) }

internal fun List<String>.after(address: String, action: AddressAction): List<String> {
    val index = indexOf(address)
    if (index < 0) return this
    return when (action) {
        AddressAction.USE_FIRST -> if (index == 0) this else moved(index, 0)
        AddressAction.MOVE_UP -> if (index == 0) this else moved(index, index - 1)
        AddressAction.MOVE_DOWN -> if (index == lastIndex) this else moved(index, index + 1)
        AddressAction.REMOVE -> if (size == 1) this else this - address
    }
}

private fun List<String>.moved(from: Int, to: Int): List<String> = toMutableList().apply { add(to, removeAt(from)) }

/** 没有添加、用户看过说明后还可以添加的地址。 */
internal val AddAddressResult.canAddAnyway: String?
    get() = when (this) {
        is AddAddressResult.Failed -> unverifiedAddress
        is AddAddressResult.Redirected -> address
        else -> null
    }
