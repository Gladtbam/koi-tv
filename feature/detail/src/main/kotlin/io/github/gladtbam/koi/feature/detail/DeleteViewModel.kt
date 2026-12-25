package io.github.gladtbam.koi.feature.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.ItemDeletion
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 删除影片走到了哪一步。文件删了不能恢复，所以要确认两次。 */
sealed interface DeleteStep {

    /** 第一次确认，说明会删掉什么。[paths] 是服务器列出的文件和文件夹，还没读到或者服务器不提供时为空。 */
    data class Asking(val paths: List<String> = emptyList()) : DeleteStep

    /** 第二次确认。 */
    data object Confirming : DeleteStep

    data object Deleting : DeleteStep

    data object Failed : DeleteStep

    /** 删掉了，这一页该关上了。 */
    data object Deleted : DeleteStep
}

/** 详情页的“删除”：两次确认后才向服务器发请求。 */
@HiltViewModel
class DeleteViewModel @Inject constructor(private val deletion: ItemDeletion) : ViewModel() {

    private val _step = MutableStateFlow<DeleteStep?>(null)

    /** 没在删除时为 null。 */
    val step: StateFlow<DeleteStep?> = _step.asStateFlow()

    fun ask(itemId: String) {
        if (!_step.compareAndSet(null, DeleteStep.Asking())) return
        viewModelScope.launch {
            val paths = deletion.paths(itemId)
            _step.update { if (it is DeleteStep.Asking) DeleteStep.Asking(paths) else it }
        }
    }

    fun confirmOnce() = _step.update { if (it is DeleteStep.Asking) DeleteStep.Confirming else it }

    fun confirmTwice(itemId: String) {
        if (!_step.compareAndSet(DeleteStep.Confirming, DeleteStep.Deleting)) return
        viewModelScope.launch {
            _step.value = if (deletion.delete(itemId)) DeleteStep.Deleted else DeleteStep.Failed
        }
    }

    /** 取消，或者看完了没删成的提示。已经发出请求后不能取消。 */
    fun dismiss() = _step.update { if (it == DeleteStep.Deleting || it == DeleteStep.Deleted) it else null }
}
