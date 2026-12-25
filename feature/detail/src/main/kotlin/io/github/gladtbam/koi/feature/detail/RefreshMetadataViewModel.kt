package io.github.gladtbam.koi.feature.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.ServerAdmin
import io.github.gladtbam.koi.core.model.MediaItem
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 刷新资料走到了哪一步。 */
enum class RefreshStep {
    /** 选补全缺少的，还是全部替换。 */
    CHOOSING,

    /** 全部替换会覆盖手动改过的，再确认一次。 */
    CONFIRMING_REPLACE,

    REQUESTING,

    /** 服务器答应了，正在刷新。 */
    ACCEPTED,

    FAILED,
}

/** 详情页的“刷新资料”，只有管理员能用。服务器刷新完以后页面怎么更新见 [ServerAdmin.refreshMetadata]。 */
@HiltViewModel
class RefreshMetadataViewModel @Inject constructor(private val admin: ServerAdmin) : ViewModel() {

    val available: StateFlow<Boolean> = admin.available.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    private val _step = MutableStateFlow<RefreshStep?>(null)

    /** 没在刷新时为 null。 */
    val step: StateFlow<RefreshStep?> = _step.asStateFlow()

    /** 上一次的请求服务器还没回答时不做什么。 */
    fun ask() = _step.update { if (it == RefreshStep.REQUESTING) it else RefreshStep.CHOOSING }

    fun fillMissing(item: MediaItem) = request(item, replaceAll = false, from = RefreshStep.CHOOSING)

    fun askReplaceAll() = _step.update { if (it == RefreshStep.CHOOSING) RefreshStep.CONFIRMING_REPLACE else it }

    fun replaceAll(item: MediaItem) = request(item, replaceAll = true, from = RefreshStep.CONFIRMING_REPLACE)

    /** 取消，或者结果已经提示过了。已经发出的请求不能取消。 */
    fun dismiss() = _step.update { if (it == RefreshStep.REQUESTING) it else null }

    private fun request(item: MediaItem, replaceAll: Boolean, from: RefreshStep) {
        if (!_step.compareAndSet(from, RefreshStep.REQUESTING)) return
        viewModelScope.launch {
            _step.value = if (admin.refreshMetadata(item, replaceAll)) RefreshStep.ACCEPTED else RefreshStep.FAILED
        }
    }
}
