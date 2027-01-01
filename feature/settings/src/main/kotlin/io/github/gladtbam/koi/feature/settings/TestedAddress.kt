package io.github.gladtbam.koi.feature.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import io.github.gladtbam.koi.core.data.network.LocalNetworkAccess
import io.github.gladtbam.koi.core.model.PhoneField
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** 保存、清除一个地址的结果。填的不对时不保存；保存后马上试一次，不能用也留着，也许只是这会儿连不上。 */
enum class AddressResult { INVALID, TESTING, WORKS, UNREACHABLE, REMOVED }

/** 填一个地址，保存后马上试一次能不能用：加密 DNS 和下载镜像。[address] 是保存着的。 */
abstract class TestedAddressViewModel(val address: StateFlow<String?>, private val localNetwork: LocalNetworkAccess) :
    ViewModel() {

    private val _result = MutableStateFlow<AddressResult?>(null)
    val result: StateFlow<AddressResult?> = _result.asStateFlow()

    private var testing: Job? = null

    /** 换成统一的写法；填的不对时返回 null。 */
    protected abstract fun normalize(text: String): String?

    /** 保存 [address]，为 null 时清除。 */
    protected abstract fun store(address: String?)

    protected abstract suspend fun works(address: String): Boolean

    fun save(text: String) {
        testing?.cancel()
        val address = normalize(text)
        if (address == null) {
            val again = _result.value == AddressResult.INVALID
            if (again) _result.value = null
            testing = viewModelScope.launch {
                // 又填错一次：说明先消失一下再出来，看得出、读屏也听得出刚才那次也不对
                if (again) delay(REPEATED_RESULT_DELAY_MS)
                _result.value = AddressResult.INVALID
            }
            return
        }
        store(address)
        _result.value = AddressResult.TESTING
        testing = viewModelScope.launch {
            // 可以搭在家里
            localNetwork.request(address)
            _result.value = if (works(address)) AddressResult.WORKS else AddressResult.UNREACHABLE
        }
    }

    fun remove() {
        testing?.cancel()
        store(null)
        _result.value = AddressResult.REMOVED
    }

    private companion object {
        const val REPEATED_RESULT_DELAY_MS = 150L
    }
}

@Composable
internal fun TestedAddressPage(
    viewModel: TestedAddressViewModel,
    labels: SavedTextLabels,
    textOf: (AddressResult) -> Int,
    phoneField: PhoneField,
    modifier: Modifier = Modifier,
) {
    val address by viewModel.address.collectAsStateWithLifecycle()
    val result by viewModel.result.collectAsStateWithLifecycle()
    SavedTextPage(
        labels = labels,
        saved = address,
        result = result?.let {
            val failed = it == AddressResult.INVALID || it == AddressResult.UNREACHABLE
            SavedTextResult(stringResource(textOf(it)), failed)
        },
        onSave = viewModel::save,
        onRemove = viewModel::remove,
        phoneField = phoneField,
        modifier = modifier,
    )
}
