package io.github.gladtbam.koi.feature.login

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.LoginProxy
import io.github.gladtbam.koi.core.ui.ProxyEdit
import io.github.gladtbam.koi.core.ui.ProxyInput
import io.github.gladtbam.koi.core.ui.ProxyUiState
import io.github.gladtbam.koi.core.ui.toSaved
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/** 添加服务器时填的代理，见 [LoginProxy]。能不能用，回去按“连接”就知道，这里不试。 */
@HiltViewModel
class LoginProxyViewModel @Inject constructor(private val login: LoginProxy) : ViewModel() {

    private val result = MutableStateFlow<ProxyEdit?>(null)

    val uiState: StateFlow<ProxyUiState> =
        combine(login.proxy, result) { proxy, result -> ProxyUiState(proxy?.toSaved(), loaded = true, result) }
            .stateIn(viewModelScope, SharingStarted.Eagerly, ProxyUiState())

    fun save(input: ProxyInput) {
        val proxy = input.toProxy(login.proxy.value)
        if (proxy != null) login.setProxy(proxy)
        result.value = ProxyEdit(if (proxy == null) ProxyEdit.Kind.INVALID else ProxyEdit.Kind.SAVED)
    }

    fun remove() {
        login.setProxy(null)
        result.value = ProxyEdit(ProxyEdit.Kind.REMOVED)
    }
}
