package io.github.gladtbam.koi.server.jellyfin

import io.github.gladtbam.koi.core.model.ItemDetail
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibrary
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.libraryApi
import org.jellyfin.sdk.api.client.extensions.showApi
import org.jellyfin.sdk.api.client.extensions.userViewApi
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.SortOrder
import org.jellyfin.sdk.model.api.MediaType as JellyfinMediaType

@Singleton
internal class JellyfinLibraryService @Inject constructor(
    private val clients: JellyfinClients,
) : MediaLibraryService {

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

    override suspend fun itemDetail(session: Session, itemId: String): ServerResult<ItemDetail> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) { api ->
            // 单个条目的接口默认返回全部字段，包括版本、音轨和字幕
            val item = api.libraryApi.getItem(itemId = UUID.fromString(itemId), userId = session.userUuid).content
            ServerResult.Success(item.toItemDetail(session.server.baseUrl))
        }

    override suspend fun seasons(session: Session, seriesId: String): ServerResult<List<MediaItem>> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) { api ->
            val result = api.showApi.getSeasons(
                seriesId = UUID.fromString(seriesId),
                userId = session.userUuid,
                isMissing = false,
                enableUserData = true,
                enableImageTypes = CARD_IMAGE_TYPES,
                imageTypeLimit = 1,
            ).content
            ServerResult.Success(result.items.map { it.toMediaItem(session.server.baseUrl) })
        }

    override suspend fun episodes(session: Session, seriesId: String, seasonId: String): ServerResult<List<MediaItem>> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) { api ->
            val result = api.showApi.getEpisodes(
                seriesId = UUID.fromString(seriesId),
                userId = session.userUuid,
                seasonId = UUID.fromString(seasonId),
                fields = listOf(ItemFields.OVERVIEW),
                isMissing = false,
                enableUserData = true,
                enableImageTypes = CARD_IMAGE_TYPES,
                imageTypeLimit = 1,
            ).content
            ServerResult.Success(result.items.map { it.toMediaItem(session.server.baseUrl) })
        }

    override suspend fun seriesNextUp(session: Session, seriesId: String): ServerResult<MediaItem?> =
        call(session) { api ->
            // Jellyfin 的“接下来”只按看完的集往后推：一集都没看完时总是第一集，
            // 哪怕刚看了一半第 2 季第 11 集。所以先看最近一次看的是哪一集，没看完就接着看它
            val lastPlayed = api.libraryApi.getItems(
                userId = session.userUuid,
                parentId = UUID.fromString(seriesId),
                recursive = true,
                includeItemTypes = listOf(BaseItemKind.EPISODE),
                sortBy = listOf(ItemSortBy.DATE_PLAYED),
                sortOrder = listOf(SortOrder.DESCENDING),
                limit = 1,
                enableUserData = true,
                enableImageTypes = CARD_IMAGE_TYPES,
                imageTypeLimit = 1,
                enableTotalRecordCount = false,
            ).content.items.firstOrNull()?.toMediaItem(session.server.baseUrl)
            if (lastPlayed?.resumePositionMillis != null) return@call ServerResult.Success(lastPlayed)

            val result = api.showApi.getNextUp(
                userId = session.userUuid,
                seriesId = UUID.fromString(seriesId),
                limit = 1,
                enableUserData = true,
                enableImageTypes = CARD_IMAGE_TYPES,
                imageTypeLimit = 1,
                enableTotalRecordCount = false,
                enableResumable = true,
                enableRewatching = false,
            ).content
            ServerResult.Success(result.items.firstOrNull()?.toMediaItem(session.server.baseUrl))
        }

    private suspend fun <T> call(
        session: Session,
        notFound: ServerError = ServerError.UNKNOWN,
        block: suspend (ApiClient) -> ServerResult<T>,
    ): ServerResult<T> = clients.call(session, TAG, notFound, block)

    private val Session.userUuid: UUID get() = UUID.fromString(userId)

    private companion object {
        const val TAG = "JellyfinLibraryService"

        /** 卡片用得到的图片类型，其他类型的图片标签不用下载。 */
        val CARD_IMAGE_TYPES = listOf(ImageType.PRIMARY, ImageType.THUMB, ImageType.BACKDROP)
    }
}
