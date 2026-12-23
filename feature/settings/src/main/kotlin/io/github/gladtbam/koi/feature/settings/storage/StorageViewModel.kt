package io.github.gladtbam.koi.feature.settings.storage

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class StorageUiState(
    /** 还没算出来时为 null。 */
    val usage: StorageUsage? = null,
    /** 正在清除的一类。 */
    val clearing: StorageKind? = null,
)

@HiltViewModel
class StorageViewModel @Inject constructor(private val storage: KoiStorage) : ViewModel() {

    private val _uiState = MutableStateFlow(StorageUiState())
    val uiState: StateFlow<StorageUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            val usage = storage.usage()
            _uiState.update { it.copy(usage = usage) }
        }
    }

    /** 清除一类文件；正在清除时，或者这一类本来就是空的时什么也不做。 */
    fun clear(kind: StorageKind) {
        val state = _uiState.value
        if (state.clearing != null || (state.usage?.clearable?.get(kind) ?: 0) == 0L) return
        _uiState.update { it.copy(clearing = kind) }
        viewModelScope.launch {
            try {
                storage.clear(kind)
            } catch (_: IOException) {
                // 存储空间满时连清单都改不了；下面重新算，没清掉的照样列着
            }
            _uiState.value = StorageUiState(storage.usage())
        }
    }
}
