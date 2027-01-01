package io.github.gladtbam.koi.server.jellyfin

import io.github.gladtbam.koi.core.model.FilmPart
import io.github.gladtbam.koi.core.model.ItemDetail
import io.github.gladtbam.koi.core.model.ItemLibrary
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import java.util.UUID
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import org.jellyfin.sdk.api.client.extensions.libraryApi
import org.jellyfin.sdk.api.client.extensions.userDataApi
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.api.MetadataRefreshMode
import org.jellyfin.sdk.model.api.UpdateUserItemDataDto

/** 单个条目：详情，标记、删除和刷新资料。 */
internal class JellyfinItemLibrary(clients: JellyfinClients) :
    JellyfinLibraryPart(clients),
    ItemLibrary {

    override suspend fun setFavorite(session: Session, itemId: String, favorite: Boolean): ServerResult<Unit> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) { api ->
            val id = UUID.fromString(itemId)
            if (favorite) {
                api.userDataApi.markFavoriteItem(itemId = id, userId = session.userUuid)
            } else {
                api.userDataApi.unmarkFavoriteItem(itemId = id, userId = session.userUuid)
            }
            ServerResult.Success(Unit)
        }

    override suspend fun setPlayed(session: Session, itemId: String, played: Boolean): ServerResult<Unit> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) { api ->
            val id = UUID.fromString(itemId)
            if (played) {
                api.userDataApi.markPlayedItem(itemId = id, userId = session.userUuid)
            } else {
                api.userDataApi.markUnplayedItem(itemId = id, userId = session.userUuid)
            }
            ServerResult.Success(Unit)
        }

    // Jellyfin 按有没有播放进度列“继续观看”，没有单独隐藏的接口。只清进度，看过的标记不动
    override suspend fun removeFromResume(session: Session, itemId: String): ServerResult<Unit> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) { api ->
            api.userDataApi.updateItemUserData(
                itemId = UUID.fromString(itemId),
                userId = session.userUuid,
                data = UpdateUserItemDataDto(playbackPositionTicks = 0),
            )
            ServerResult.Success(Unit)
        }

    override suspend fun itemDetail(session: Session, itemId: String): ServerResult<ItemDetail> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) { api ->
            // 单个条目的接口默认返回全部字段，包括版本、音轨和字幕
            val item = api.libraryApi.getItem(itemId = UUID.fromString(itemId), userId = session.userUuid).content
            ServerResult.Success(item.toItemDetail(session.server.baseUrl))
        }

    override suspend fun similarItems(session: Session, itemId: String, limit: Int): ServerResult<List<MediaItem>> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) { api ->
            val result =
                api.cards(
                    session,
                    "/Items/$itemId/Similar",
                    mapOf(
                        "limit" to limit,
                        "fields" to listOf(ItemFields.ORIGINAL_TITLE, ItemFields.RECURSIVE_ITEM_COUNT),
                    ),
                )
            ServerResult.Success(result.items.toMediaItems(session.server.baseUrl))
        }

    override suspend fun extras(session: Session, itemId: String): ServerResult<List<MediaItem>> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) { api ->
            val (trailers, features) = coroutineScope {
                val trailers = async { api.cardList(session, "/Items/$itemId/LocalTrailers") }
                val features = async { api.cardList(session, "/Items/$itemId/SpecialFeatures") }
                trailers.await() to features.await()
            }
            ServerResult.Success((trailers + features).toMediaItems(session.server.baseUrl))
        }

    override suspend fun additionalParts(session: Session, itemId: String): ServerResult<List<FilmPart>> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) { api ->
            ServerResult.Success(
                api.cards(session, "/Videos/$itemId/AdditionalParts", emptyMap()).items
                    .map { it.toFilmPart(session.server.baseUrl) },
            )
        }

    override suspend fun deleteItem(session: Session, itemId: String): ServerResult<Unit> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) { api ->
            api.libraryApi.deleteItem(itemId = UUID.fromString(itemId))
            ServerResult.Success(Unit)
        }

    // Jellyfin 没有接口能问会删掉哪些文件
    override suspend fun deletePaths(session: Session, itemId: String): ServerResult<List<String>> =
        ServerResult.Success(emptyList())

    override suspend fun refreshLibraries(session: Session): ServerResult<Unit> = call(session) { api ->
        api.libraryApi.refreshLibrary()
        ServerResult.Success(Unit)
    }

    // 文件夹一类的条目（剧集、季）服务器总是连里面的一起刷新
    override suspend fun refreshMetadata(session: Session, item: MediaItem, replaceAll: Boolean): ServerResult<Unit> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) { api ->
            api.libraryApi.refreshItem(
                itemId = UUID.fromString(item.id),
                metadataRefreshMode = MetadataRefreshMode.FULL_REFRESH,
                imageRefreshMode = MetadataRefreshMode.FULL_REFRESH,
                replaceAllMetadata = replaceAll,
                replaceAllImages = false,
            )
            ServerResult.Success(Unit)
        }
}
