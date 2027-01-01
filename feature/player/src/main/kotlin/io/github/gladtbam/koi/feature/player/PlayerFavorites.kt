package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.data.UnsavedChanges
import io.github.gladtbam.koi.core.data.UserDataActions
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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

    /** 读过的、刚改过的，按条目记。换集、放到影片的下一段以后不用再读。 */
    private val known = mutableMapOf<String, Boolean>()
    private val changes = mutableMapOf<String, UnsavedChanges<Boolean>>()
    private var toggling: Job? = null

    override fun load() {
        val playing = stage.playing ?: return
        show()
        scope.launch {
            read(playing, playing.item.favoriteId)
            playing.item.seriesId?.let { read(playing, it) }
            show()
        }
    }

    override fun set(favorite: Boolean, wholeSeries: Boolean) {
        val item = stage.playing?.item ?: return
        save(if (wholeSeries) item.seriesId ?: return else item.favoriteId, favorite)
    }

    /** 连着按几下时一下一下来。按完马上退出播放时也要读完再存。 */
    override fun toggle() {
        val playing = stage.playing ?: return
        val previous = toggling
        toggling = scope.launch {
            withContext(NonCancellable) {
                previous?.join()
                val id = playing.item.seriesId ?: playing.item.favoriteId
                when (val now = read(playing, id)) {
                    null -> notify(PlayerNotice.FAVORITE_FAILED)
                    else -> {
                        save(id, !now)
                        notify(if (now) PlayerNotice.FAVORITE_REMOVED else PlayerNotice.FAVORITE_ADDED)
                    }
                }
            }
        }
    }

    /** [id] 收藏了没有，读不到时为 null。 */
    private suspend fun read(playing: PlayingItem, id: String): Boolean? {
        known[id]?.let { return it }
        if (id == playing.item.id) return playing.item.favorite
        val detail = library.itemDetail(playing.session, id) as? ServerResult.Success ?: return null
        // 读的时候改过的以改的为准，读到的是改之前的
        return known.getOrPut(id) { detail.value.item.favorite }
    }

    private fun save(id: String, favorite: Boolean) {
        // 还没读到时，改的就是和现在不同的那样
        val savedOne = changes.getOrPut(id) { UnsavedChanges() }.change(known[id] ?: !favorite, favorite)
        mark(id, favorite)
        userData.setFavorite(id, favorite) { error ->
            scope.launch {
                savedOne()?.let { mark(id, it) }
                // 令牌失效时马上会回到登录页
                if (error != ServerError.SESSION_EXPIRED) notify(PlayerNotice.FAVORITE_FAILED)
            }
        }
    }

    private fun mark(id: String, favorite: Boolean) {
        known[id] = favorite
        show()
    }

    private fun show() = stage.update {
        val item = it.item
        val marks = FavoriteMarks(known[item.favoriteId] ?: item.favorite, item.seriesId?.let(known::get))
        it.copy(favorites = marks)
    }

    /** 收藏的是哪个条目：分段影片的每一段都算那部影片。 */
    private val MediaItem.favoriteId: String get() = part?.filmId ?: id
}
