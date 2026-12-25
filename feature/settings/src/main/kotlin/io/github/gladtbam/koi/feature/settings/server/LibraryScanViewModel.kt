package io.github.gladtbam.koi.feature.settings.server

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.ServerAdmin
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** 扫描媒体库的请求到了哪一步。扫描要多久、有没有扫完，服务器不会告诉 Koi。 */
enum class LibraryScanState { IDLE, REQUESTING, STARTED, FAILED }

/** 设置里的“扫描媒体库”：让当前账号的服务器查找新加、改动和删掉的文件。 */
@HiltViewModel
class LibraryScanViewModel @Inject constructor(private val admin: ServerAdmin) : ViewModel() {

    private val _state = MutableStateFlow(LibraryScanState.IDLE)
    val state: StateFlow<LibraryScanState> = _state.asStateFlow()

    fun scan() {
        if (_state.value == LibraryScanState.REQUESTING) return
        _state.value = LibraryScanState.REQUESTING
        viewModelScope.launch {
            _state.value = if (admin.scanLibraries()) LibraryScanState.STARTED else LibraryScanState.FAILED
        }
    }
}
