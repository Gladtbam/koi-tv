package io.github.gladtbam.koi.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.AfterPlay
import io.github.gladtbam.koi.core.data.FinishedTitle
import io.github.gladtbam.koi.core.data.HomeLayout
import io.github.gladtbam.koi.core.data.HomeLayoutRepository
import io.github.gladtbam.koi.core.data.MediaLibraries
import io.github.gladtbam.koi.core.data.PlaybackEvents
import io.github.gladtbam.koi.core.data.ReadySession
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.data.SidebarKeys
import io.github.gladtbam.koi.core.data.isSidebarShown
import io.github.gladtbam.koi.core.data.remote.RemoteControl
import io.github.gladtbam.koi.core.data.sidebarKeys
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
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 左侧导航里设置上面的一项，[key] 见 [SidebarKeys]。[shown] 为 false 是用户设成了不显示。 */
data class SideItem(val key: String, val shown: Boolean = true, val library: MediaLibrary? = null)

/**
 * 左侧导航里有哪些，按什么顺序。整个应用共用一份，换账号时重新读取媒体库。
 *
 * 读取失败时导航里没有媒体库；下次打开导航时再试（[reloadIfFailed]）。
 * 令牌失效不在这里处理，首页会发现并退出登录。服务器上的内容变了时也重新读，可能多了、少了媒体库。
 *
 * 和首页共用 [MediaLibraries]：启动时两边同时要，只向服务器读一次。
 * 顺序和不显示的在设置里的“首页和侧栏”改，存在 [HomeLayout] 里。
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
        combine(readySession.session, sessionRepository.activeSession, reloads) { session, active, _ ->
            session to (session ?: active)?.key
        }
            .distinctUntilChanged { old, new -> old.first == null && old == new }
            .transformLatest { (session, account) ->
                // 换账号时先清空，不要在新账号的页面上显示上一个账号的媒体库；新账号的服务器可能一直连不上
                if (account != null && account != shownAccount) {
                    shownAccount = account
                    emit(emptyList())
                }
                // 还没选账号，或者正在重新核对服务器的地址：页面还在，列表先留着
                if (session == null) return@transformLatest
                failed = false
                when (val loaded = mediaLibraries.get(session)) {
                    is ServerResult.Success -> emit(loaded.value.filter { it.type.browseKind != null })
                    is ServerResult.Failure -> failed = true
                }
            }

    @OptIn(ExperimentalCoroutinesApi::class)
    private val layout: Flow<HomeLayout> = sessionRepository.activeSession
        .map { it?.key }
        .distinctUntilChanged()
        .flatMapLatest { key -> key?.let(homeLayouts::layout) ?: flowOf(HomeLayout()) }

    /** 导航里设置上面的各项，按用户排的顺序。媒体库还没读到时先列别的。 */
    val sideItems: StateFlow<List<SideItem>> =
        combine(allLibraries.onStart { emit(emptyList()) }, layout) { libraries, layout ->
            val byId = libraries.associateBy { it.id }
            layout.sidebarKeys(SidebarKeys.defaults(libraries)).map { key ->
                SideItem(key, layout.isSidebarShown(key), SidebarKeys.libraryId(key)?.let(byId::get))
            }
        }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** 这个账号的媒体库，设成了在导航里不显示的也在里面。 */
    val libraries: StateFlow<List<MediaLibrary>> = sideItems
        .map { items -> items.mapNotNull { it.library } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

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
