package io.github.gladtbam.koi.feature.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.RememberedChoice
import io.github.gladtbam.koi.core.data.RememberedChoices
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.model.MediaItem
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** 详情页的“记住的选择”：为 [item] 所在的剧记住的音轨、字幕、画面比例等，可以清除。 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel(assistedFactory = RememberedViewModel.Factory::class)
class RememberedViewModel @AssistedInject constructor(
    @Assisted private val item: MediaItem,
    private val sessions: SessionRepository,
    private val remembered: RememberedChoices,
) : ViewModel() {

    @AssistedFactory
    interface Factory {
        fun create(item: MediaItem): RememberedViewModel
    }

    val choices: StateFlow<List<RememberedChoice>> = sessions.activeSession
        .flatMapLatest { session -> session?.let { remembered.of(it, item) } ?: flowOf(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** 清除 [choice] 这一样，为 null 时全部清除；清好以后调用 [then]。 */
    fun forget(choice: RememberedChoice?, then: () -> Unit) {
        viewModelScope.launch {
            val session = sessions.activeSession.first() ?: return@launch
            remembered.forget(session, item, choice)
            then()
        }
    }
}
