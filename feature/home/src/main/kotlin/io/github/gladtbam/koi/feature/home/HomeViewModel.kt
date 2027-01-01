package io.github.gladtbam.koi.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.CustomHomeRow
import io.github.gladtbam.koi.core.data.HomeLayoutRepository
import io.github.gladtbam.koi.core.data.HomeSuggestions
import io.github.gladtbam.koi.core.data.MediaLibraries
import io.github.gladtbam.koi.core.data.NewItems
import io.github.gladtbam.koi.core.data.NextUp
import io.github.gladtbam.koi.core.data.PlaybackEvents
import io.github.gladtbam.koi.core.data.RefreshCause
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.data.SignOut
import io.github.gladtbam.koi.core.data.network.LocalNetworkAccess
import io.github.gladtbam.koi.core.model.MediaLibraryService
import javax.inject.Inject
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 首页按顺序显示：继续观看、接下来、收藏、推荐，每个视频库最近添加的内容，以及自己加的行（[CustomHomeRow]）。
 * 顺序和显示哪些行可以在设置里按账号调整（[HomeLayoutRepository]），不显示的行不向服务器要。
 *
 * 媒体库列表读取失败时整页显示错误；其他行失败只是不显示那一行，后台刷新时保留那一行原来的内容。
 * 任何一个请求发现令牌失效，就删掉本地会话，应用随之回到登录流程。
 * 播放结束、收藏或标记看过以后在后台刷新，让“继续观看”、进度条和收藏跟上；在别的设备上看了什么、
 * 媒体库里多了什么时也刷新。
 */
@OptIn(FlowPreview::class)
@HiltViewModel
class HomeViewModel @Inject constructor(
    private val sessionRepository: SessionRepository,
    libraryService: MediaLibraryService,
    private val signOut: SignOut,
    playbackEvents: PlaybackEvents,
    mediaLibraries: MediaLibraries,
    private val homeLayouts: HomeLayoutRepository,
    suggestions: HomeSuggestions,
    nextUp: NextUp,
    private val newItems: NewItems,
    private val localNetwork: LocalNetworkAccess,
) : ViewModel() {

    private val loader =
        HomeRowsLoader(sessionRepository, libraryService, mediaLibraries, homeLayouts, suggestions, nextUp)

    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    private var loadJob: Job? = null

    init {
        refresh()
        viewModelScope.launch {
            // 在设置里给账号改了名字
            val key = sessionRepository.activeSession.filterNotNull().first().key
            sessionRepository.activeSession.collect { session ->
                if (session?.key == key) _uiState.update { it.copy(accountName = session.displayName) }
            }
        }
        viewModelScope.launch {
            // 在设置里改了首页的行：回到首页时已经按新的布局排好。只改了侧栏、屏保、打开时进入哪一页时不用重新读，
            // 连着移动几次只读一遍
            val session = sessionRepository.activeSession.first() ?: return@launch
            homeLayouts.layout(session.key)
                .map { it.copy(hiddenLibraries = emptySet(), screensaverExcluded = emptySet(), startLibrary = null) }
                .distinctUntilChanged()
                .drop(1)
                .debounce(LAYOUT_SETTLE_MS)
                .collect { refresh(quiet = true) }
        }
        viewModelScope.launch {
            playbackEvents.refreshOnChange(_uiState) { cause ->
                val fromServer = cause == RefreshCause.SERVER_CHANGE
                // 第一次还没读完时不用打断，这时读到的就是新的
                if (fromServer && _uiState.value.content == HomeContent.Loading &&
                    loadJob?.isActive == true
                ) {
                    return@refreshOnChange
                }
                refresh(quiet = true, keepSuggestions = fromServer)
            }
        }
    }

    fun refresh() = refresh(quiet = false)

    /** 连不上时用户按了重试：服务器在局域网里、又没有允许连接局域网时，再问一次。 */
    fun retry() {
        viewModelScope.launch {
            sessionRepository.activeSession.first()?.let { localNetwork.request(it.server.baseUrl) }
            refresh()
        }
    }

    /**
     * [quiet] 为 true 时是后台刷新：页面照原样留着，读取失败也不变，不显示加载中和错误。
     * [keepSuggestions] 为 true 时“推荐”还是原来那一批。
     */
    private fun refresh(quiet: Boolean, keepSuggestions: Boolean = false) {
        if (_uiState.value.loggingOut) return
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            val session = sessionRepository.activeSession.first() ?: return@launch
            _uiState.update {
                it.copy(
                    accountName = session.displayName,
                    serverName = session.server.name,
                    // 已经有内容时刷新不清空，避免画面闪一下
                    content = if (quiet || it.content is HomeContent.Rows) it.content else HomeContent.Loading,
                )
            }
            var marked = false
            val shown = (_uiState.value.content as? HomeContent.Rows)?.rows.orEmpty()
            loader.load(session, shown, keepFailedRows = quiet, keepSuggestions) { loaded ->
                _uiState.update {
                    val keep = quiet && loaded is HomeContent.Error && it.content != HomeContent.Loading
                    if (keep) it else it.copy(content = loaded)
                }
                // 各行都出来了再问哪些是新的，不和它们抢；没读到时原来标着的不变
                if (!marked && loaded is HomeContent.Rows && loaded.rows.any { it is HomeRow.Items && it.marksNew }) {
                    marked = true
                    launch { newItems.get(session)?.let { ids -> _uiState.update { it.copy(newItems = ids) } } }
                }
            }
        }
    }

    fun logout() {
        if (_uiState.value.loggingOut) return
        _uiState.update { it.copy(loggingOut = true) }
        loadJob?.cancel()
        viewModelScope.launch {
            signOut(sessionRepository.activeSession.first() ?: return@launch)
        }
    }

    private companion object {
        /** 首页布局停下来这么久没再改，才按新的布局重新读。 */
        const val LAYOUT_SETTLE_MS = 500L
    }
}
