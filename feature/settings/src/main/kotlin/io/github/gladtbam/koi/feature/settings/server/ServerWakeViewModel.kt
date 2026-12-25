package io.github.gladtbam.koi.feature.settings.server

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.ServerWaker
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.model.normalizeMacAddress
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ServerWakeUiState(
    val serverName: String = "",
    /** 保存着的 MAC 地址，没填过为 null。 */
    val macAddress: String? = null,
    /** 上一次操作的结果；还没有操作过时为 null。 */
    val result: ServerWakeResult? = null,
)

enum class ServerWakeResult { SAVED, REMOVED, INVALID }

/** 设置里的“唤醒服务器”：填当前账号所在服务器的 MAC 地址，打开 Koi 时用它唤醒服务器。 */
@HiltViewModel
class ServerWakeViewModel @Inject constructor(
    private val sessionRepository: SessionRepository,
    private val waker: ServerWaker,
) : ViewModel() {

    private val result = MutableStateFlow<ServerWakeResult?>(null)

    val uiState: StateFlow<ServerWakeUiState> = combine(sessionRepository.activeSession, result) { session, result ->
        ServerWakeUiState(session?.server?.name.orEmpty(), session?.server?.macAddress, result)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, ServerWakeUiState())

    fun save(text: String) {
        val macAddress = normalizeMacAddress(text)
        if (macAddress == null) result.value = ServerWakeResult.INVALID else store(macAddress, ServerWakeResult.SAVED)
    }

    fun remove() = store(null, ServerWakeResult.REMOVED)

    private fun store(macAddress: String?, done: ServerWakeResult) {
        viewModelScope.launch {
            waker.setMacAddress(sessionRepository.activeSession.first()?.server ?: return@launch, macAddress)
            result.value = done
        }
    }
}
