package io.github.gladtbam.koi.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.MediaLibraries
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.model.MediaLibrary
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.browseKind
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update

/**
 * 左侧导航里的媒体库。整个应用共用一份，换账号时重新读取。
 *
 * 读取失败时导航里只有首页和设置；下次打开导航时再试（[reloadIfFailed]）。
 * 令牌失效不在这里处理，首页会发现并退出登录。
 *
 * 和首页共用 [MediaLibraries]：启动时两边同时要，只向服务器读一次。
 */
@HiltViewModel
class NavigationViewModel @Inject constructor(
    sessionRepository: SessionRepository,
    private val mediaLibraries: MediaLibraries,
) : ViewModel() {

    private val reloads = MutableStateFlow(0)

    /** 上一次读取失败了；还在读或者读成功了都不重读。 */
    @Volatile
    private var failed = false

    @OptIn(ExperimentalCoroutinesApi::class)
    val libraries: StateFlow<List<MediaLibrary>> = combine(
        // 只看换没换账号：会话里记下转码权限之类的不用重读
        sessionRepository.activeSession.distinctUntilChangedBy { it?.key to it?.accessToken },
        reloads,
    ) { session, _ -> session }
        .transformLatest { session ->
            // 换账号时先清空，不要在新账号的页面上显示上一个账号的媒体库
            emit(emptyList())
            failed = false
            if (session == null) return@transformLatest
            when (val loaded = mediaLibraries.get(session)) {
                is ServerResult.Success -> emit(loaded.value.filter { it.type.browseKind != null })
                is ServerResult.Failure -> failed = true
            }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** 打开导航时：上次没读到就再读一次。 */
    fun reloadIfFailed() {
        if (failed) reloads.update { it + 1 }
    }
}
