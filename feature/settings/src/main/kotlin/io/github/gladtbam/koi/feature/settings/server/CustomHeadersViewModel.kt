package io.github.gladtbam.koi.feature.settings.server

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.CustomHeaders
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.model.HeaderRules
import io.github.gladtbam.koi.core.ui.CustomHeadersUiState
import io.github.gladtbam.koi.core.ui.HeaderEdit
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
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

/** 设置里的“自定义请求头”：当前账号所在服务器的。 */
@HiltViewModel
class CustomHeadersViewModel @Inject constructor(
    private val sessions: SessionRepository,
    private val headers: CustomHeaders,
) : ViewModel() {

    private val result = MutableStateFlow<HeaderEdit?>(null)

    @OptIn(ExperimentalCoroutinesApi::class)
    private val names = sessions.activeSession.map { it?.server?.id }.distinctUntilChanged()
        .flatMapLatest { serverId -> if (serverId == null) flowOf(null) else headers.headerNames(serverId) }

    val uiState: StateFlow<CustomHeadersUiState> = combine(names, result, ::CustomHeadersUiState)
        .stateIn(viewModelScope, SharingStarted.Eagerly, CustomHeadersUiState())

    val serverName: StateFlow<String> = sessions.activeSession.map { it?.server?.name.orEmpty() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, "")

    fun add(name: String, value: String) {
        viewModelScope.launch {
            val server = sessions.activeSession.first()?.server ?: return@launch
            val header = HeaderRules.clean(name, value)
            val problem = HeaderRules.problem(header, server.type, existing = headers.headerNames(server.id).first())
            if (problem == null) headers.putHeader(server.id, header)
            result.value = if (problem == null) HeaderEdit.Added(header.name) else HeaderEdit.Refused(problem)
        }
    }

    fun remove(name: String) {
        viewModelScope.launch {
            headers.removeHeader(sessions.activeSession.first()?.server?.id ?: return@launch, name)
            result.value = HeaderEdit.Removed(name)
        }
    }
}
