package io.github.gladtbam.koi.server.jellyfin

import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibrary
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jellyfin.sdk.Jellyfin
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.libraryApi
import org.jellyfin.sdk.api.client.extensions.showApi
import org.jellyfin.sdk.api.client.extensions.userViewApi
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.api.MediaType as JellyfinMediaType

@Singleton
class JellyfinLibraryService @Inject constructor(
    private val jellyfin: Jellyfin,
) : MediaLibraryService {

    private var cachedClient: Pair<Session, ApiClient>? = null

    override suspend fun libraries(session: Session): ServerResult<List<MediaLibrary>> = call(session) { api ->
        val views = api.userViewApi.getUserViews(userId = session.userUuid, includeHidden = false).content
        ServerResult.Success(views.items.map { it.toMediaLibrary(session.server.baseUrl) })
    }

    override suspend fun resumeItems(session: Session, limit: Int): ServerResult<List<MediaItem>> =
        call(session) { api ->
            val result = api.libraryApi.getResumeItems(
                userId = session.userUuid,
                limit = limit,
                mediaTypes = listOf(JellyfinMediaType.VIDEO),
                enableUserData = true,
                enableImageTypes = CARD_IMAGE_TYPES,
                imageTypeLimit = 1,
                enableTotalRecordCount = false,
            ).content
            ServerResult.Success(result.items.map { it.toMediaItem(session.server.baseUrl) })
        }

    override suspend fun nextUp(session: Session, limit: Int): ServerResult<List<MediaItem>> = call(session) { api ->
        val result = api.showApi.getNextUp(
            userId = session.userUuid,
            limit = limit,
            enableUserData = true,
            enableImageTypes = CARD_IMAGE_TYPES,
            imageTypeLimit = 1,
            enableTotalRecordCount = false,
            // 看了一半的集已经在“继续观看”里，这里不重复
            enableResumable = false,
            enableRewatching = false,
        ).content
        ServerResult.Success(result.items.map { it.toMediaItem(session.server.baseUrl) })
    }

    override suspend fun latestItems(
        session: Session,
        library: MediaLibrary,
        limit: Int,
    ): ServerResult<List<MediaItem>> = call(session) { api ->
        val items = api.libraryApi.getLatestMedia(
            userId = session.userUuid,
            parentId = UUID.fromString(library.id),
            limit = limit,
            enableUserData = true,
            enableImageTypes = CARD_IMAGE_TYPES,
            imageTypeLimit = 1,
            groupItems = true,
        ).content
        ServerResult.Success(items.map { it.toMediaItem(session.server.baseUrl) })
    }

    /** 已登录后的请求：401 表示令牌失效，404 表示条目不存在。 */
    private suspend fun <T> call(session: Session, block: suspend (ApiClient) -> ServerResult<T>): ServerResult<T> =
        withContext(Dispatchers.IO) {
            callJellyfin(TAG, unauthorized = ServerError.SESSION_EXPIRED, notFound = ServerError.UNKNOWN) {
                block(client(session))
            }
        }

    /** 同一个会话复用一个客户端；换了账号或令牌就新建一个。 */
    @Synchronized
    private fun client(session: Session): ApiClient {
        cachedClient?.let { (cachedSession, client) -> if (cachedSession == session) return client }
        return jellyfin.createApi(baseUrl = session.server.baseUrl, accessToken = session.accessToken)
            .also { cachedClient = session to it }
    }

    private val Session.userUuid: UUID get() = UUID.fromString(userId)

    private companion object {
        const val TAG = "JellyfinLibraryService"

        /** 卡片用得到的图片类型，其他类型的图片标签不用下载。 */
        val CARD_IMAGE_TYPES = listOf(ImageType.PRIMARY, ImageType.THUMB, ImageType.BACKDROP)
    }
}
