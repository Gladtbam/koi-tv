package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.data.UserDataActions
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.ServerResult
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** 正在放的收藏了没有：[item] 是这一集（这部电影），[series] 是整部剧，不是单集、还没读到时为 null。 */
data class FavoriteMarks(val item: Boolean, val series: Boolean? = null)

/** 见 [FavoriteActions]。在 [userData] 里存，按完马上退出播放也能存上。 */
class PlayerFavorites internal constructor(
    private val scope: CoroutineScope,
    private val stage: PlayerStage,
    private val library: MediaLibraryService,
    private val userData: UserDataActions,
    private val notify: (PlayerNotice) -> Unit,
) : FavoriteActions {
    class Factory @Inject constructor(private val library: MediaLibraryService, private val userData: UserDataActions) {
        internal fun create(scope: CoroutineScope, stage: PlayerStage, notify: (PlayerNotice) -> Unit) =
            PlayerFavorites(scope, stage, library, userData, notify)
    }

    /** 读过的或者刚改过的那部剧。换集以后不用再读。 */
    private var series: Pair<String, Boolean>? = null
    private var loading: Job? = null

    override fun load() {
        if (loading?.isActive == true) return
        loading = scope.launch { stage.playing?.let { readSeries(it) } }
    }

    override fun set(favorite: Boolean, wholeSeries: Boolean) {
        // 读到的是改之前的，不能拿它盖掉刚改的
        loading?.cancel()
        val item = stage.playing?.item ?: return
        save(item, favorite, wholeSeries, announce = false)
    }

    override fun toggle() {
        val playing = stage.playing ?: return
        if (loading?.isActive == true) loading?.cancel()
        loading = scope.launch {
            val wholeSeries = playing.item.seriesId != null
            val now = if (wholeSeries) readSeries(playing) else marks(playing.item).item
            if (now ==
                null
            ) {
                notify(PlayerNotice.FAVORITE_FAILED)
            } else {
                save(playing.item, !now, wholeSeries, announce = true)
            }
        }
    }

    /** 整部剧收藏了没有，读不到时为 null。 */
    private suspend fun readSeries(playing: PlayingItem): Boolean? {
        val id = playing.item.seriesId ?: return null
        val favorite = series?.takeIf { it.first == id }?.second
            ?: (library.itemDetail(playing.session, id) as? ServerResult.Success)?.value?.item?.favorite
            ?: return null
        series = id to favorite
        show(playing.item) { it.copy(series = favorite) }
        return favorite
    }

    private fun save(item: MediaItem, favorite: Boolean, wholeSeries: Boolean, announce: Boolean) {
        // 分段影片的每一段都算那部影片
        val id = (if (wholeSeries) item.seriesId else item.part?.filmId ?: item.id) ?: return
        fun mark(value: Boolean) {
            if (wholeSeries) series = id to value
            show(item) { if (wholeSeries) it.copy(series = value) else it.copy(item = value) }
        }
        mark(favorite)
        if (announce) notify(if (favorite) PlayerNotice.FAVORITE_ADDED else PlayerNotice.FAVORITE_REMOVED)
        userData.setFavorite(id, favorite) {
            scope.launch {
                // 又改过的不动，看后面那次存没存上
                if (marked(item, wholeSeries) == favorite) mark(!favorite)
                notify(PlayerNotice.FAVORITE_FAILED)
            }
        }
    }

    /** 已经换到别的条目时不改。 */
    private fun show(item: MediaItem, change: (FavoriteMarks) -> FavoriteMarks) = stage.update {
        if (it.item.id == item.id) it.copy(favorites = change(it.favoriteMarks)) else it
    }

    private fun marks(item: MediaItem) = stage.ready?.favoriteMarks ?: FavoriteMarks(item.favorite)

    private fun marked(item: MediaItem, wholeSeries: Boolean) = if (wholeSeries) series?.second else marks(item).item
}
