package io.github.gladtbam.koi.feature.detail

import io.github.gladtbam.koi.core.data.UnsavedChanges
import io.github.gladtbam.koi.core.data.UserDataActions
import io.github.gladtbam.koi.core.model.ServerError
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** 详情页上的收藏和看过：先改界面，没存上再改回来并提示。 */
internal class ItemMarks(
    private val page: DetailPage,
    private val userData: UserDataActions,
    private val scope: CoroutineScope,
) {
    private val _failed = MutableStateFlow(false)

    /** 没存上时为 true，几秒后自动变回 false。 */
    val failed: StateFlow<Boolean> = _failed.asStateFlow()

    private var failedJob: Job? = null
    private val favoriteChanges = UnsavedChanges<Boolean>()
    private val playedChanges = UnsavedChanges<Watched>()

    /** 收藏或取消收藏这一项（剧集页是整部剧）。先改界面，没存上再改回来。 */
    fun toggleFavorite() {
        val item = page.item ?: return
        val favorite = !item.favorite
        val savedOne = favoriteChanges.change(item.favorite, favorite)
        page.updateItem(item.id) { it.copy(favorite = favorite) }
        userData.setFavorite(item.id, favorite) { error ->
            savedOne()?.let { saved -> page.updateItem(item.id) { it.copy(favorite = saved) } }
            onNotSaved(error)
        }
    }

    /** 电影、单集、视频：标记为看过或没看过，进度一起清掉。 */
    fun togglePlayed() {
        val state = page.playable ?: return
        val item = state.detail.item
        val played = !item.played
        val marked = item.copy(played = played, progress = null, resumePositionMillis = null)
        val savedOne = playedChanges.change(item.watched(), marked.watched())
        page.updateItem(item.id) { it.with(marked.watched()) }
        userData.setPlayed(item.id, played) { error ->
            savedOne()?.let { saved -> page.updateItem(item.id) { it.with(saved) } }
            onNotSaved(error)
        }
    }

    /** 单集：这一集和之前的都标记为看过。 */
    fun markPlayedUpTo() {
        val episode = page.playable?.detail?.item ?: return
        userData.markPlayedUpTo(episode, ::onNotSaved)
    }

    /** 剧集页：把整部剧或某一季 [itemId] 标记为看过或没看过。存下后刷新单集列表和主按钮。 */
    fun setPlayed(itemId: String, played: Boolean) {
        userData.setPlayed(itemId, played, ::onNotSaved)
    }

    /** 没存上时短暂提示；令牌失效时马上会回到登录页，不用提示。 */
    private fun onNotSaved(error: ServerError) {
        if (error == ServerError.SESSION_EXPIRED) return
        failedJob?.cancel()
        _failed.value = true
        failedJob = scope.launch {
            delay(FAILED_MILLIS)
            _failed.value = false
        }
    }

    private companion object {
        const val FAILED_MILLIS = 3_000L
    }
}
