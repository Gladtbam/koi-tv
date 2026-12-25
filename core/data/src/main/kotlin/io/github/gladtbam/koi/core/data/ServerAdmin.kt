package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * 只有服务器管理员能做的操作。都是让服务器自己去做，它答应了就返回，不等做完。
 *
 * 没有权限时 Jellyfin 回的是 401 或 403，和令牌失效分不开，所以都不因为它退出登录；真失效了，下一个请求会发现。
 */
@Singleton
class ServerAdmin @Inject constructor(
    private val sessions: SessionRepository,
    private val library: MediaLibraryService,
    private val events: PlaybackEvents,
    @param:ApplicationScope private val scope: CoroutineScope,
) {
    /** 当前账号是不是管理员，不是时不显示这些操作。 */
    val available: Flow<Boolean> = sessions.activeSession.map { it?.administrator == true }.distinctUntilChanged()

    /** 扫描所有媒体库里新加、改动和删掉的文件，返回服务器有没有开始。 */
    suspend fun scanLibraries(): Boolean = request { library.refreshLibraries(it) }

    /**
     * 重新读取 [item] 的资料，返回服务器有没有答应；[replaceAll] 见 [MediaLibraryService.refreshMetadata]。
     * 服务器做完时不会通知，过一会儿让各页面刷新两次：一部电影几秒就好，单集多的剧要久一些。
     * 这时用户多半已经在看别的了，按服务器上变了来刷新，不打乱正在看的那一行。
     */
    suspend fun refreshMetadata(item: MediaItem, replaceAll: Boolean): Boolean {
        val accepted = request { library.refreshMetadata(it, item, replaceAll) }
        if (accepted) {
            scope.launch {
                for (pause in REFRESH_AFTER_MS) {
                    delay(pause)
                    events.onServerChanged()
                }
            }
        }
        return accepted
    }

    /** 在应用级作用域里发，按完马上离开页面也能发完。 */
    private suspend fun request(call: suspend (Session) -> ServerResult<Unit>): Boolean = scope.async {
        val session = sessions.activeSession.first() ?: return@async false
        call(session) is ServerResult.Success
    }.await()

    private companion object {
        /** 答应以后等 5 秒刷新一次，再等 20 秒刷新一次。 */
        val REFRESH_AFTER_MS = longArrayOf(5_000, 20_000)
    }
}
