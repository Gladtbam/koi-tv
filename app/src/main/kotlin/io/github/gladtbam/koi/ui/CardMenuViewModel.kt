package io.github.gladtbam.koi.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.NextUp
import io.github.gladtbam.koi.core.data.Rewatches
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.data.UserDataActions
import io.github.gladtbam.koi.core.data.canMarkPlayedUpTo
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.PlaybackRequest
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerType
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/**
 * 按住确认键打开的卡片菜单是给哪张卡片的。[inResumeRow] 表示它在“继续观看”里，可以移除；
 * [inNextUp] 表示它是“接下来”里的，可以不再列出这部剧。
 * [inHistory] 表示它在观看历史里，看了一半的也能标记为没看过，从历史里去掉。
 * [rewatching] 表示它是正在重看的剧接下来的一集，可以停止重看。
 */
data class CardMenuTarget(
    val item: MediaItem,
    val inResumeRow: Boolean = false,
    val inNextUp: Boolean = false,
    val inHistory: Boolean = false,
    val rewatching: Boolean = false,
)

/** 卡片菜单里的操作，按显示的顺序。 */
enum class CardAction {
    /** 从上次看到的地方继续。 */
    RESUME,

    /** 没有进度时的播放。 */
    PLAY,
    PLAY_FROM_START,

    /** 从头播放，不记录这次观看。 */
    PLAY_UNRECORDED,
    MARK_PLAYED,
    MARK_UNPLAYED,

    /** 这一集和之前的都标记为看过。 */
    MARK_PLAYED_UP_TO,
    ADD_FAVORITE,
    REMOVE_FAVORITE,
    OPEN_SERIES,
    STOP_REWATCHING,
    REMOVE_FROM_RESUME,

    /** “接下来”里不再列出这部剧，又看了以后自动恢复。 */
    DROP_SERIES,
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
        add(CardAction.PLAY_UNRECORDED)
    }
    val mark =
        (if (item.played) CardAction.MARK_UNPLAYED else CardAction.MARK_PLAYED).takeIf { playable || wholeSeries }
    val favorite = if (item.favorite) CardAction.REMOVE_FAVORITE else CardAction.ADD_FAVORITE
    if (item.type != MediaType.OTHER) {
        // 标记整部剧会改掉每一集的记录，不放在打开菜单时焦点所在的第一项，免得多按一下就改了
        val forget = CardAction.MARK_UNPLAYED.takeIf { inHistory && !item.played }
        addAll(if (wholeSeries) listOfNotNull(favorite, mark) else listOfNotNull(mark, forget, favorite))
    }
    // 会改掉很多集的记录，不放在单集的“标记为已看”旁边
    if (item.canMarkPlayedUpTo) add(CardAction.MARK_PLAYED_UP_TO)
    if (item.type == MediaType.EPISODE && item.seriesId != null) add(CardAction.OPEN_SERIES)
    if (rewatching && item.seriesId != null) add(CardAction.STOP_REWATCHING)
    if (inResumeRow) add(CardAction.REMOVE_FROM_RESUME)
    // 正在重看的有“停止重看”
    if (inNextUp && !rewatching && item.seriesId != null) add(CardAction.DROP_SERIES)
}

/** 从菜单里直接播放：版本、音轨和字幕由播放页按记住的选择和设置来定。 */
fun CardMenuTarget.playRequest(fromStart: Boolean, recorded: Boolean = true) = PlaybackRequest(
    itemId = item.id,
    startPositionMillis = item.resumePositionMillis.takeUnless { fromStart } ?: 0,
    recorded = recorded,
)

/** 执行卡片菜单里要存下来的操作。 */
@HiltViewModel
class CardMenuViewModel @Inject constructor(
    sessionRepository: SessionRepository,
    private val userData: UserDataActions,
    private val rewatches: Rewatches,
    private val nextUp: NextUp,
) : ViewModel() {

    /** 正在重看的各部剧接下来的一集，它们的卡片菜单里有“停止重看”。 */
    val rewatchedEpisodes: StateFlow<Set<String>> =
        rewatches.episodeIds.stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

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
            CardAction.MARK_PLAYED -> userData.setPlayed(id, played = true, ::onFailed)
            CardAction.MARK_UNPLAYED -> userData.setPlayed(id, played = false, ::onFailed)
            CardAction.MARK_PLAYED_UP_TO -> userData.markPlayedUpTo(target.item, ::onFailed)
            CardAction.ADD_FAVORITE -> userData.setFavorite(id, favorite = true, ::onFailed)
            CardAction.REMOVE_FAVORITE -> userData.setFavorite(id, favorite = false, ::onFailed)
            CardAction.REMOVE_FROM_RESUME -> userData.removeFromResume(id, ::onFailed)
            CardAction.STOP_REWATCHING -> target.item.seriesId?.let(rewatches::stop)
            CardAction.DROP_SERIES -> nextUp.drop(target.item)
            CardAction.RESUME, CardAction.PLAY, CardAction.PLAY_FROM_START, CardAction.PLAY_UNRECORDED,
            CardAction.OPEN_SERIES,
            -> Unit
        }
    }

    private fun onFailed(error: ServerError) {
        if (error != ServerError.SESSION_EXPIRED) _failed.tryEmit(Unit)
    }
}
