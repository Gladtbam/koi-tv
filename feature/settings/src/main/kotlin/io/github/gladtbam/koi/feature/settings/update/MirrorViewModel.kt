package io.github.gladtbam.koi.feature.settings.update

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.DownloadMirror
import io.github.gladtbam.koi.core.data.network.LocalNetworkAccess
import io.github.gladtbam.koi.core.data.normalizeMirrorAddress
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** 保存、清除镜像的结果。填的不对时不保存；保存后马上试一次能不能用，不能用也留着，也许只是这会儿连不上。 */
enum class MirrorResult { INVALID, TESTING, WORKS, UNREACHABLE, REMOVED }

/** 设置里的“下载镜像”。 */
@HiltViewModel
class MirrorViewModel @Inject constructor(
    private val mirror: DownloadMirror,
    private val localNetwork: LocalNetworkAccess,
) : ViewModel() {
    val address: StateFlow<String?> = mirror.address

    private val _result = MutableStateFlow<MirrorResult?>(null)
    val result: StateFlow<MirrorResult?> = _result.asStateFlow()

    private var testing: Job? = null

    fun save(text: String) {
        testing?.cancel()
        val address = normalizeMirrorAddress(text)
        if (address == null) {
            val again = _result.value == MirrorResult.INVALID
            if (again) _result.value = null
            testing = viewModelScope.launch {
                // 又填错一次：说明先消失一下再出来，看得出、读屏也听得出刚才那次也不对
                if (again) delay(REPEATED_RESULT_DELAY_MS)
                _result.value = MirrorResult.INVALID
            }
            return
        }
        mirror.set(address)
        _result.value = MirrorResult.TESTING
        testing = viewModelScope.launch {
            // 镜像可以搭在家里
            localNetwork.request(address)
            _result.value = if (mirror.works(address)) MirrorResult.WORKS else MirrorResult.UNREACHABLE
        }
    }

    fun remove() {
        testing?.cancel()
        mirror.set(null)
        _result.value = MirrorResult.REMOVED
    }

    private companion object {
        const val REPEATED_RESULT_DELAY_MS = 150L
    }
}
