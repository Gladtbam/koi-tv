package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.errorOrNull
import io.github.gladtbam.koi.core.model.orNull
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first

/** 从服务器删除电影、单集或视频，文件也一起删掉，不能恢复。要不要删由界面向用户确认。 */
@Singleton
class ItemDeletion @Inject constructor(
    private val sessions: SessionRepository,
    private val library: MediaLibraryService,
    private val stoppedReports: StoppedReports,
    private val events: PlaybackEvents,
    @param:ApplicationScope private val scope: CoroutineScope,
) {
    /** 会删掉哪些文件和文件夹；服务器不提供或者没读到时为空。 */
    suspend fun paths(itemId: String): List<String> {
        val session = sessions.activeSession.first() ?: return emptyList()
        return library.deletePaths(session, itemId).orNull().orEmpty()
    }

    /**
     * 返回有没有删掉。在应用级作用域里做，中途离开页面也会做完，再让各页面刷新。
     *
     * 出错时再查一次条目还在不在：文件多或者磁盘慢时，请求超时了服务器也可能已经删完。
     * 令牌失效时这里不退出登录，下一个请求会发现。
     */
    suspend fun delete(itemId: String): Boolean = scope.async {
        val session = sessions.activeSession.first() ?: return@async false
        val deleted = library.deleteItem(session, itemId) is ServerResult.Success || isGone(session, itemId)
        if (deleted) {
            stoppedReports.forget(session, itemId)
            events.onUserDataChanged(itemId)
        }
        deleted
    }.await()

    private suspend fun isGone(session: Session, itemId: String): Boolean =
        library.itemDetail(session, itemId).errorOrNull == ServerError.ITEM_NOT_FOUND
}
