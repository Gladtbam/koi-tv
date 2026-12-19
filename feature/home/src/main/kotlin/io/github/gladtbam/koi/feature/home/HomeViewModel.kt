package io.github.gladtbam.koi.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.MediaLibraries
import io.github.gladtbam.koi.core.data.PlaybackEvents
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.model.LibraryType
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibrary
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.ServerAuthenticator
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.browseKind
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class HomeUiState(
    val userName: String = "",
    val serverName: String = "",
    val content: HomeContent = HomeContent.Loading,
    val loggingOut: Boolean = false,
)

sealed interface HomeContent {
    data object Loading : HomeContent

    /** 服务器上没有用户能访问的媒体库。 */
    data object Empty : HomeContent

    data class Error(val error: ServerError) : HomeContent

    data class Rows(val rows: List<HomeRow>) : HomeContent
}

/** 首页的一行。 */
sealed interface HomeRow {
    /** 在列表里的唯一标识，用来保持滚动和焦点位置。 */
    val key: String

    data class Items(
        override val key: String,
        val title: RowTitle,
        val style: CardStyle,
        val items: List<MediaItem>,
    ) : HomeRow

    data class Libraries(val libraries: List<MediaLibrary>) : HomeRow {
        override val key: String get() = "libraries"
    }
}

sealed interface RowTitle {
    data object ContinueWatching : RowTitle
    data object NextUp : RowTitle
    data class Latest(val libraryName: String) : RowTitle
}

enum class CardStyle {
    /** 竖版海报，2:3。 */
    POSTER,

    /** 横版缩略图，16:9。 */
    THUMB,
}

/**
 * 首页按顺序显示：继续观看、接下来、我的媒体库，以及每个视频库最近添加的内容。
 * “我的媒体库”只列 Koi 能浏览的媒体库，音乐、图书、照片这些不列。
 *
 * 媒体库列表读取失败时整页显示错误；其他行失败只是不显示那一行。
 * 任何一个请求发现令牌失效，就删掉本地会话，应用随之回到登录流程。
 * 播放结束后在后台刷新，让“继续观看”和进度条跟上。
 */
@HiltViewModel
class HomeViewModel @Inject constructor(
    private val sessionRepository: SessionRepository,
    private val libraryService: MediaLibraryService,
    private val authenticator: ServerAuthenticator,
    playbackEvents: PlaybackEvents,
    private val mediaLibraries: MediaLibraries,
) : ViewModel() {

    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    private var loadJob: Job? = null

    init {
        refresh()
        viewModelScope.launch {
            playbackEvents.playbackStopped.collect { refresh(quiet = true) }
        }
    }

    fun refresh() = refresh(quiet = false)

    /** [quiet] 为 true 时是后台刷新：已经有内容的话，读取失败也保留原来的内容，不显示错误。 */
    private fun refresh(quiet: Boolean) {
        if (_uiState.value.loggingOut) return
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            val session = sessionRepository.activeSession.first() ?: return@launch
            _uiState.update {
                it.copy(
                    userName = session.userName,
                    serverName = session.server.name,
                    // 已经有内容时刷新不清空，避免画面闪一下
                    content = it.content as? HomeContent.Rows ?: HomeContent.Loading,
                )
            }
            when (val loaded = load(session)) {
                null -> sessionRepository.clearActive()
                else -> _uiState.update {
                    val keep = quiet && loaded is HomeContent.Error && it.content is HomeContent.Rows
                    if (keep) it else it.copy(content = loaded)
                }
            }
        }
    }

    fun logout() {
        if (_uiState.value.loggingOut) return
        _uiState.update { it.copy(loggingOut = true) }
        loadJob?.cancel()
        viewModelScope.launch {
            // 先通知服务器再删本地会话：会话一删，这个页面马上关闭，协程也随之取消
            sessionRepository.activeSession.first()?.let { authenticator.logout(it) }
            sessionRepository.clearActive()
        }
    }

    /** 读取首页内容；令牌失效时返回 null。 */
    private suspend fun load(session: Session): HomeContent? = coroutineScope {
        // 和左侧导航共用一次读取
        val librariesCall = async { mediaLibraries.get(session) }
        val resumeCall = async { libraryService.resumeItems(session, RESUME_LIMIT) }
        val nextUpCall = async { libraryService.nextUp(session, NEXT_UP_LIMIT) }

        val libraries = when (val result = librariesCall.await()) {
            is ServerResult.Success -> result.value
            is ServerResult.Failure -> {
                resumeCall.cancel()
                nextUpCall.cancel()
                return@coroutineScope if (result.error == ServerError.SESSION_EXPIRED) {
                    null
                } else {
                    HomeContent.Error(result.error)
                }
            }
        }
        val latestCalls = libraries.filter { it.type.isVideo }.map { library ->
            library to async { libraryService.latestItems(session, library, LATEST_LIMIT) }
        }
        val resume = resumeCall.await()
        val nextUp = nextUpCall.await()
        val latest = latestCalls.map { (library, call) -> library to call.await() }

        val results = listOf(resume, nextUp) + latest.map { it.second }
        if (results.any { it is ServerResult.Failure && it.error == ServerError.SESSION_EXPIRED }) {
            return@coroutineScope null
        }
        if (libraries.isEmpty()) return@coroutineScope HomeContent.Empty

        HomeContent.Rows(
            buildList {
                addItemsRow("resume", RowTitle.ContinueWatching, CardStyle.THUMB, resume)
                addItemsRow("next-up", RowTitle.NextUp, CardStyle.THUMB, nextUp)
                val browsable = libraries.filter { it.type.browseKind != null }
                if (browsable.isNotEmpty()) add(HomeRow.Libraries(browsable))
                for ((library, result) in latest) {
                    addItemsRow("latest-${library.id}", RowTitle.Latest(library.name), library.type.latestStyle, result)
                }
            },
        )
    }

    private fun MutableList<HomeRow>.addItemsRow(
        key: String,
        title: RowTitle,
        style: CardStyle,
        result: ServerResult<List<MediaItem>>,
    ) {
        // 同一行里条目重复会让列表崩溃，去重一次
        val items = (result as? ServerResult.Success)?.value?.distinctBy { it.id }.orEmpty()
        if (items.isNotEmpty()) add(HomeRow.Items(key, title, style, items))
    }

    private val LibraryType.latestStyle: CardStyle
        get() = if (prefersLandscapeCards) CardStyle.THUMB else CardStyle.POSTER

    private companion object {
        const val RESUME_LIMIT = 12
        const val NEXT_UP_LIMIT = 12
        const val LATEST_LIMIT = 16
    }
}
