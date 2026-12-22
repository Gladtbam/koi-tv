package io.github.gladtbam.koi.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.ApplicationScope
import io.github.gladtbam.koi.core.data.PlaybackEvents
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.data.canMarkPlayedUpTo
import io.github.gladtbam.koi.core.data.markPlayedUpTo
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.PlaybackRequest
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * 按住确认键打开的卡片菜单是给哪张卡片的。[inResumeRow] 表示它在“继续观看”里，可以移除。
 * [inHistory] 表示它在观看历史里，看了一半的也能标记为没看过，从历史里去掉。
 */
data class CardMenuTarget(val item: MediaItem, val inResumeRow: Boolean = false, val inHistory: Boolean = false)

/** 卡片菜单里的操作，按显示的顺序。 */
enum class CardAction {
    /** 从上次看到的地方继续。 */
    RESUME,

    /** 没有进度时的播放。 */
    PLAY,
    PLAY_FROM_START,
    MARK_PLAYED,
    MARK_UNPLAYED,

    /** 这一集和之前的都标记为看过。 */
    MARK_PLAYED_UP_TO,
    ADD_FAVORITE,
    REMOVE_FAVORITE,
    OPEN_SERIES,
    REMOVE_FROM_RESUME,
}

/** 这张卡片能做哪些操作；一个都没有时为空，长按不打开菜单。 */
fun CardMenuTarget.actions(): List<CardAction> = buildList {
    val playable = item.type == MediaType.MOVIE || item.type == MediaType.EPISODE || item.type == MediaType.VIDEO
    val wholeSeries = item.type == MediaType.SERIES || item.type == MediaType.SEASON
    if (playable) {
        if (item.resumePositionMillis != null) {
            add(CardAction.RESUME)
            add(CardAction.PLAY_FROM_START)
        } else {
            add(CardAction.PLAY)
        }
    }
    val mark = (if (item.played) CardAction.MARK_UNPLAYED else CardAction.MARK_PLAYED).takeIf { playable || wholeSeries }
    val favorite = if (item.favorite) CardAction.REMOVE_FAVORITE else CardAction.ADD_FAVORITE
    if (item.type != MediaType.OTHER) {
        // 标记整部剧会改掉每一集的记录，不放在打开菜单时焦点所在的第一项，免得多按一下就改了
        val forget = CardAction.MARK_UNPLAYED.takeIf { inHistory && !item.played }
        addAll(if (wholeSeries) listOfNotNull(favorite, mark) else listOfNotNull(mark, forget, favorite))
    }
    // 会改掉很多集的记录，不放在单集的“标记为已看”旁边
    if (item.canMarkPlayedUpTo) add(CardAction.MARK_PLAYED_UP_TO)
    if (item.type == MediaType.EPISODE && item.seriesId != null) add(CardAction.OPEN_SERIES)
    if (inResumeRow) add(CardAction.REMOVE_FROM_RESUME)
}

/** 从菜单里直接播放：版本、音轨和字幕由播放页按记住的选择和设置来定。 */
fun CardMenuTarget.playRequest(fromStart: Boolean) = PlaybackRequest(
    itemId = item.id,
    startPositionMillis = item.resumePositionMillis.takeUnless { fromStart } ?: 0,
)

/** 执行卡片菜单里要存到服务器的操作。存下后通知各页面在后台刷新。 */
@HiltViewModel
class CardMenuViewModel @Inject constructor(
    private val sessionRepository: SessionRepository,
    private val libraryService: MediaLibraryService,
    private val playbackEvents: PlaybackEvents,
    @param:ApplicationScope private val applicationScope: CoroutineScope,
) : ViewModel() {

    /** 移出“继续观看”会不会清掉播放进度：Emby 只是不再列出，Jellyfin 只能清进度。 */
    val removingClearsProgress: StateFlow<Boolean> = sessionRepository.activeSession
        .map { it?.server?.type == ServerType.JELLYFIN }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    private val _failed = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** 没能存到服务器。 */
    val failed: SharedFlow<Unit> = _failed.asSharedFlow()

    /** 其他操作（播放、打开剧集）由界面处理，这里不做事。 */
    fun perform(target: CardMenuTarget, action: CardAction) {
        val id = target.item.id
        when (action) {
            CardAction.MARK_PLAYED -> save(id) { libraryService.setPlayed(it, id, true) }
            CardAction.MARK_UNPLAYED -> save(id) { libraryService.setPlayed(it, id, false) }
            // 出错时前面的可能已经标记了，也要刷新
            CardAction.MARK_PLAYED_UP_TO -> save(id, refreshOnFailure = true) { libraryService.markPlayedUpTo(it, target.item) }
            CardAction.ADD_FAVORITE -> save(id) { libraryService.setFavorite(it, id, true) }
            CardAction.REMOVE_FAVORITE -> save(id) { libraryService.setFavorite(it, id, false) }
            CardAction.REMOVE_FROM_RESUME -> save(id) { libraryService.removeFromResume(it, id) }
            CardAction.RESUME, CardAction.PLAY, CardAction.PLAY_FROM_START, CardAction.OPEN_SERIES -> Unit
        }
    }

    private fun save(itemId: String, refreshOnFailure: Boolean = false, block: suspend (Session) -> ServerResult<Unit>) {
        applicationScope.launch {
            val session = sessionRepository.activeSession.first() ?: return@launch
            when (val result = block(session)) {
                is ServerResult.Success -> playbackEvents.onUserDataChanged(itemId)
                is ServerResult.Failure -> if (result.error == ServerError.SESSION_EXPIRED) {
                    sessionRepository.expire(session.key)
                } else {
                    _failed.tryEmit(Unit)
                    if (refreshOnFailure) playbackEvents.onUserDataChanged(itemId)
                }
            }
        }
    }
}
