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
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ServerWakeUiState(
    val serverName: String = "",
    /** 保存着的 MAC 地址，没填过为 null。 */
    val macAddress: String? = null,
    /** 上一次操作的结果；还没有操作过时为 null。 */
    val result: ServerWakeResult? = null,
    /** 是第几次操作的结果：连着两次一样时，读屏也要再念。 */
    val attempt: Int = 0,
)

enum class ServerWakeResult { SAVED, REMOVED, INVALID }

/** 设置里的“唤醒服务器”：填当前账号所在服务器的 MAC 地址，打开 Koi 时用它唤醒服务器。 */
@HiltViewModel
class ServerWakeViewModel @Inject constructor(
    private val sessionRepository: SessionRepository,
    private val waker: ServerWaker,
) : ViewModel() {

    /** 第几次操作和它的结果。 */
    private val result = MutableStateFlow<Pair<Int, ServerWakeResult>?>(null)

    val uiState: StateFlow<ServerWakeUiState> = combine(sessionRepository.activeSession, result) { session, result ->
        ServerWakeUiState(
            session?.server?.name.orEmpty(),
            session?.server?.macAddress,
            result?.second,
            result?.first ?: 0,
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, ServerWakeUiState())

    fun save(text: String) {
        val macAddress = normalizeMacAddress(text)
        if (macAddress == null) show(ServerWakeResult.INVALID) else store(macAddress, ServerWakeResult.SAVED)
    }

    fun remove() = store(null, ServerWakeResult.REMOVED)

    private fun store(macAddress: String?, done: ServerWakeResult) {
        viewModelScope.launch {
            waker.setMacAddress(sessionRepository.activeSession.first()?.server ?: return@launch, macAddress)
            show(done)
        }
    }

    private fun show(done: ServerWakeResult) = result.update { (it?.first ?: 0) + 1 to done }
}
