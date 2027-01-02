package io.github.gladtbam.koi.server.emby

import io.github.gladtbam.koi.core.model.FilmPart
import io.github.gladtbam.koi.core.model.ItemDetail
import io.github.gladtbam.koi.core.model.ItemLibrary
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.server.common.urlEncode
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/** 单个条目：详情，标记、删除和刷新资料。 */
internal class EmbyItemLibrary(http: EmbyHttp) :
    EmbyLibraryPart(http),
    ItemLibrary {

    override suspend fun setFavorite(session: Session, itemId: String, favorite: Boolean): ServerResult<Unit> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) {
            userItemState(session, "FavoriteItems", itemId, add = favorite)
            ServerResult.Success(Unit)
        }

    override suspend fun setPlayed(session: Session, itemId: String, played: Boolean): ServerResult<Unit> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) {
            userItemState(session, "PlayedItems", itemId, add = played)
            ServerResult.Success(Unit)
        }

    override suspend fun removeFromResume(session: Session, itemId: String): ServerResult<Unit> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) {
            http.post(
                session,
                "${session.userPath}/Items/${urlEncode(itemId)}/HideFromResume",
                body = null,
                query = mapOf("Hide" to true),
            )
            ServerResult.Success(Unit)
        }

    /** 收藏和看过的标记：POST 加上，DELETE 去掉。 */
    private suspend fun userItemState(session: Session, kind: String, itemId: String, add: Boolean) {
        val path = "${session.userPath}/$kind/${urlEncode(itemId)}"
        if (add) {
            http.post(session, path, body = null)
        } else {
            http.delete(session, path)
        }
    }

    override suspend fun itemDetail(session: Session, itemId: String): ServerResult<ItemDetail> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) {
            // 单个条目的接口返回全部字段，包括版本、音轨、字幕和章节
            val body =
                http.get(
                    session,
                    "${session.userPath}/Items/${urlEncode(itemId)}",
                )
            ServerResult.Success(EmbyJson.decodeFromString<BaseItemDto>(body).toItemDetail(session.server.baseUrl))
        }

    override suspend fun similarItems(session: Session, itemId: String, limit: Int): ServerResult<List<MediaItem>> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) {
            val result = items(
                session,
                "/Items/${urlEncode(itemId)}/Similar",
                CARD_QUERY + mapOf("UserId" to session.userId, "Limit" to limit),
            )
            ServerResult.Success(result.items.toMediaItems(session.server.baseUrl))
        }

    override suspend fun extras(session: Session, itemId: String): ServerResult<List<MediaItem>> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) {
            val base = "${session.userPath}/Items/${urlEncode(itemId)}"
            val (trailers, features) = coroutineScope {
                val trailers = async { http.get(session, "$base/LocalTrailers") }
                val features = async { http.get(session, "$base/SpecialFeatures") }
                trailers.await() to features.await()
            }
            val items = EmbyJson.decodeFromString<List<BaseItemDto>>(trailers) +
                EmbyJson.decodeFromString<List<BaseItemDto>>(features)
            ServerResult.Success(items.toMediaItems(session.server.baseUrl))
        }

    override suspend fun additionalParts(session: Session, itemId: String): ServerResult<List<FilmPart>> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) {
            val query = mapOf("UserId" to session.userId, "Fields" to "UserDataLastPlayedDate")
            val result = items(session, "/Videos/${urlEncode(itemId)}/AdditionalParts", query)
            ServerResult.Success(result.items.map { it.toFilmPart(session.server.baseUrl) })
        }

    override suspend fun deleteItem(session: Session, itemId: String): ServerResult<Unit> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) {
            http.delete(session, "/Items/${urlEncode(itemId)}")
            ServerResult.Success(Unit)
        }

    override suspend fun deletePaths(session: Session, itemId: String): ServerResult<List<String>> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) {
            val body = http.get(session, "/Items/${urlEncode(itemId)}/DeleteInfo")
            ServerResult.Success(EmbyJson.decodeFromString<DeleteInfoDto>(body).paths.orEmpty())
        }

    override suspend fun refreshLibraries(session: Session): ServerResult<Unit> = call(session) {
        http.post(session, "/Library/Refresh", body = null)
        ServerResult.Success(Unit)
    }

    override suspend fun refreshMetadata(session: Session, item: MediaItem, replaceAll: Boolean): ServerResult<Unit> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) {
            http.post(
                session,
                "/Items/${urlEncode(item.id)}/Refresh",
                body = null,
                query = mapOf(
                    "MetadataRefreshMode" to "FullRefresh",
                    "ImageRefreshMode" to "FullRefresh",
                    "ReplaceAllMetadata" to replaceAll,
                    "ReplaceAllImages" to false,
                    // 不写时只刷新剧集自己，不包括各季和各集
                    "Recursive" to (item.type == MediaType.SERIES),
                ),
            )
            ServerResult.Success(Unit)
        }
}
