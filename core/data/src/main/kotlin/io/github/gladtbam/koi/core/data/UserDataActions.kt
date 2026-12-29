package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * 收藏、标记看过、移出“继续观看”。详情页和卡片菜单都用它，存下以后要做的事才一致：
 * 通知各页面在后台刷新，断网时没报成的旧进度不再补报，令牌失效时退出登录。
 *
 * 在应用级作用域里存，按完马上离开页面也能存上。没存上时调 `onFailed`；令牌失效（[ServerError.SESSION_EXPIRED]）
 * 时也调，但不用提示，马上会回到登录页。
 */
@Singleton
class UserDataActions @Inject constructor(
    private val sessions: SessionRepository,
    private val library: MediaLibraryService,
    private val stoppedReports: StoppedReports,
    private val events: PlaybackEvents,
    @param:ApplicationScope private val scope: CoroutineScope,
) {
    fun setFavorite(itemId: String, favorite: Boolean, onFailed: (ServerError) -> Unit) =
        save(itemId, onFailed) { library.setFavorite(it, itemId, favorite) }

    /** [itemId] 可以是整部剧或一季。 */
    fun setPlayed(itemId: String, played: Boolean, onFailed: (ServerError) -> Unit) =
        save(itemId, onFailed) { setPlayed(it, itemId, played) }

    /** [episode] 和它之前的单集都标记为看过。出错时前面的可能已经标记了，也要刷新。 */
    fun markPlayedUpTo(episode: MediaItem, onFailed: (ServerError) -> Unit) =
        save(episode.id, onFailed, changedOnFailure = true) { session ->
            library.markPlayedUpTo(session, episode) { setPlayed(session, it, played = true) }
        }

    fun removeFromResume(itemId: String, onFailed: (ServerError) -> Unit) = save(itemId, onFailed) { session ->
        library.removeFromResume(session, itemId).also {
            if (it is ServerResult.Success) stoppedReports.forget(session, itemId)
        }
    }

    private suspend fun setPlayed(session: Session, itemId: String, played: Boolean): ServerResult<Unit> =
        library.setPlayed(session, itemId, played).also {
            if (it is ServerResult.Success) stoppedReports.forget(session, itemId)
        }

    private fun save(
        itemId: String,
        onFailed: (ServerError) -> Unit,
        changedOnFailure: Boolean = false,
        block: suspend (Session) -> ServerResult<Unit>,
    ) {
        scope.launch {
            val session = sessions.activeSession.first() ?: return@launch
            events.whileChanging {
                val error = (block(session) as? ServerResult.Failure)?.error
                if (error != null) onFailed(error)
                when {
                    error == ServerError.SESSION_EXPIRED -> sessions.expire(session.key)
                    error == null || changedOnFailure -> events.onUserDataChanged(itemId)
                }
            }
        }
    }
}
