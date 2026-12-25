package io.github.gladtbam.koi.feature.login

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.LoginHeaders
import io.github.gladtbam.koi.core.model.HeaderRules
import io.github.gladtbam.koi.core.ui.CustomHeadersUiState
import io.github.gladtbam.koi.core.ui.HeaderEdit
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/** 添加服务器时填的自定义请求头，见 [LoginHeaders]。 */
@HiltViewModel
class LoginHeadersViewModel @Inject constructor(private val headers: LoginHeaders) : ViewModel() {

    private val result = MutableStateFlow<HeaderEdit?>(null)

    val uiState: StateFlow<CustomHeadersUiState> = combine(headers.names, result, ::CustomHeadersUiState)
        .stateIn(viewModelScope, SharingStarted.Eagerly, CustomHeadersUiState())

    fun add(name: String, value: String) {
        val header = HeaderRules.clean(name, value)
        val problem = HeaderRules.problem(header, type = null, existing = headers.names.value)
        if (problem == null) headers.put(header)
        result.value = if (problem == null) HeaderEdit.Added(header.name) else HeaderEdit.Refused(problem)
    }

    fun remove(name: String) {
        headers.remove(name)
        result.value = HeaderEdit.Removed(name)
    }
}
