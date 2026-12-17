package io.github.gladtbam.koi.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.model.MediaLibrary
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.browseKind
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update

/**
 * 左侧导航里的媒体库。整个应用共用一份，换账号时重新读取。
 *
 * 读取失败时导航里只有首页和设置；下次打开导航时再试（[reloadIfEmpty]）。
 * 令牌失效不在这里处理，首页会发现并退出登录。
 */
@HiltViewModel
class NavigationViewModel @Inject constructor(
    sessionRepository: SessionRepository,
    private val libraryService: MediaLibraryService,
) : ViewModel() {

    private val reloads = MutableStateFlow(0)

    @OptIn(ExperimentalCoroutinesApi::class)
    val libraries: StateFlow<List<MediaLibrary>> = combine(sessionRepository.activeSession, reloads) { session, _ -> session }
        .transformLatest { session ->
            // 换账号时先清空，不要在新账号的页面上显示上一个账号的媒体库
            emit(emptyList())
            if (session == null) return@transformLatest
            val loaded = libraryService.libraries(session) as? ServerResult.Success ?: return@transformLatest
            emit(loaded.value.filter { it.type.browseKind != null })
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun reloadIfEmpty() {
        if (libraries.value.isEmpty()) reloads.update { it + 1 }
    }
}
