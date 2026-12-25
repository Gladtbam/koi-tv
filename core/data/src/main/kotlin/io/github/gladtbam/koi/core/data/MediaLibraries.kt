package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.MediaLibrary
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope

/**
 * 账号的媒体库列表。侧边导航和首页都要，启动时会同时要：同一账号同时要时只向服务器读一次，
 * 读到的结果用 [CACHE_MS]。读取失败不留，下次再读。
 *
 * 请求在应用的作用域里进行，要的那一方离开页面也不会打断，别的页面接着用。
 */
@Singleton
class MediaLibraries internal constructor(
    private val libraryService: MediaLibraryService,
    scope: CoroutineScope,
    now: () -> Long,
) {

    @Inject
    constructor(libraryService: MediaLibraryService, @ApplicationScope scope: CoroutineScope) :
        this(libraryService, scope, { System.nanoTime() / 1_000_000 })

    private val requests = SharedServerRequests<List<MediaLibrary>>(scope, now, { CACHE_MS })

    suspend fun get(session: Session): ServerResult<List<MediaLibrary>> =
        requests.get(session) { libraryService.libraries(session) }

    /** 服务器上的内容变了，可能多了、少了媒体库或者改了名：下次重新读。返回原来读到的，没有时为 null。 */
    suspend fun drop(session: Session): List<MediaLibrary>? = requests.drop(session)

    internal companion object {
        const val CACHE_MS = 5 * 60 * 1000L
    }
}
