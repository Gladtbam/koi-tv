package io.github.gladtbam.koi.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.AfterPlay
import io.github.gladtbam.koi.core.data.FinishedTitle
import io.github.gladtbam.koi.core.data.HomeLayoutRepository
import io.github.gladtbam.koi.core.data.MediaLibraries
import io.github.gladtbam.koi.core.data.PlaybackEvents
import io.github.gladtbam.koi.core.data.ReadySession
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.data.remote.RemoteControl
import io.github.gladtbam.koi.core.model.MediaLibrary
import io.github.gladtbam.koi.core.model.RemotePage
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.browseKind
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 左侧导航里的媒体库。整个应用共用一份，换账号时重新读取。
 *
 * 读取失败时导航里只有首页和设置；下次打开导航时再试（[reloadIfFailed]）。
 * 令牌失效不在这里处理，首页会发现并退出登录。服务器上的内容变了时也重新读，可能多了、少了媒体库。
 *
 * 和首页共用 [MediaLibraries]：启动时两边同时要，只向服务器读一次。
 * 在设置里设成不显示的媒体库（[io.github.gladtbam.koi.core.data.HomeLayout.hiddenLibraries]）不列出。
 */
@HiltViewModel
class NavigationViewModel @Inject constructor(
    sessionRepository: SessionRepository,
    private val mediaLibraries: MediaLibraries,
    private val homeLayouts: HomeLayoutRepository,
    private val readySession: ReadySession,
    playbackEvents: PlaybackEvents,
    remoteControl: RemoteControl,
    afterPlay: AfterPlay,
) : ViewModel() {

    /** 手机上按了首页、搜索或设置。 */
    val openRequests: SharedFlow<RemotePage> = remoteControl.openRequests

    /** 刚放完、没有接着自动播放的片子。 */
    val finishedTitles: SharedFlow<FinishedTitle> = afterPlay.finished

    private val reloads = MutableStateFlow(0)

    /** 上一次读取失败了；还在读或者读成功了都不重读。 */
    @Volatile
    private var failed = false

    /** 列表是哪个账号的。 */
    private var shownAccount: String? = null

    @OptIn(ExperimentalCoroutinesApi::class)
    private val allLibraries: Flow<List<MediaLibrary>> =
        combine(readySession.session, reloads) { session, _ -> session }
            .transformLatest { session ->
                // 还没选账号，或者正在重新核对服务器的地址：页面还在，列表先留着
                if (session == null) return@transformLatest
                // 换账号时先清空，不要在新账号的页面上显示上一个账号的媒体库
                if (session.key != shownAccount) emit(emptyList())
                shownAccount = session.key
                failed = false
                when (val loaded = mediaLibraries.get(session)) {
                    is ServerResult.Success -> {
                        emit(loaded.value.filter { it.type.browseKind != null })
                        // 打开 Koi 时进入的那一页，标题是存下来的
                        val layout = homeLayouts.layout(session.key).first()
                        if (layout.withCurrentStart(loaded.value) != layout) {
                            homeLayouts.update(session.key) { it.withCurrentStart(loaded.value) }
                        }
                    }
                    is ServerResult.Failure -> failed = true
                }
            }

    @OptIn(ExperimentalCoroutinesApi::class)
    private val hiddenLibraries: Flow<Set<String>> = sessionRepository.activeSession
        .map { it?.key }
        .distinctUntilChanged()
        .flatMapLatest { key ->
            key?.let { homeLayouts.layout(it).map { layout -> layout.hiddenLibraries } } ?: flowOf(emptySet())
        }

    val libraries: StateFlow<List<MediaLibrary>> = combine(allLibraries, hiddenLibraries) { libraries, hidden ->
        libraries.filter { it.id !in hidden }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    init {
        // 播放时攒着的变化，放完后和自己引起的刷新一起做，所以两种原因都看。没有变化时用的是缓存，不会真的请求
        viewModelScope.launch { playbackEvents.refreshes.collect { reloads.update { it + 1 } } }
    }

    /** 服务器上没有 [id] 这个媒体库了。读不到列表时不算，可能只是一时连不上。 */
    suspend fun isLibraryGone(id: String): Boolean {
        val loaded = mediaLibraries.get(readySession.session.filterNotNull().first())
        return loaded is ServerResult.Success && loaded.value.none { it.id == id }
    }

    /** 打开导航时：上次没读到就再读一次。 */
    fun reloadIfFailed() {
        if (failed) reloads.update { it + 1 }
    }
}
