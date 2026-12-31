package io.github.gladtbam.koi.feature.detail

import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.model.ItemDetail
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update

/** 详情页现在显示的内容。页面的几部分（[TrackChoices]、[SeriesEpisodes]、[ItemMarks]）都从这里读，也改这里。 */
internal class DetailPage(private val sessions: SessionRepository) {

    val state = MutableStateFlow<DetailUiState>(DetailUiState.Loading)

    val playable: DetailUiState.Playable? get() = state.value as? DetailUiState.Playable

    val series: DetailUiState.Series? get() = state.value as? DetailUiState.Series

    /** 页面上的条目，剧集页是整部剧；还没读到时为 null。 */
    val item: MediaItem? get() = playable?.detail?.item ?: series?.detail?.item

    suspend fun session(): Session? = sessions.activeSession.first()

    /** 令牌失效了：删掉会话，应用随之回到登录页。 */
    suspend fun expire(session: Session) = sessions.expire(session)

    inline fun updatePlayable(transform: (DetailUiState.Playable) -> DetailUiState.Playable) {
        state.update { if (it is DetailUiState.Playable) transform(it) else it }
    }

    inline fun updateSeries(transform: (DetailUiState.Series) -> DetailUiState.Series) {
        state.update { if (it is DetailUiState.Series) transform(it) else it }
    }

    /** 改页面上的条目 [itemId]；页面已经换成别的内容时不动。 */
    fun updateItem(itemId: String, transform: (MediaItem) -> MediaItem) {
        fun ItemDetail.updated() = if (item.id == itemId) copy(item = transform(item)) else this
        updatePlayable { it.copy(detail = it.detail.updated()) }
        updateSeries { it.copy(detail = it.detail.updated()) }
    }

    /** 成功时返回结果；失败时显示错误（令牌失效则退出登录），返回 null。 */
    suspend fun <T> valueOrFail(session: Session, result: ServerResult<T>): T? = when (result) {
        is ServerResult.Success -> result.value
        is ServerResult.Failure -> {
            if (result.isSessionExpired()) expire(session) else state.value = DetailUiState.Error(result.error)
            null
        }
    }
}

internal fun ServerResult<*>.isSessionExpired() = this is ServerResult.Failure && error == ServerError.SESSION_EXPIRED
