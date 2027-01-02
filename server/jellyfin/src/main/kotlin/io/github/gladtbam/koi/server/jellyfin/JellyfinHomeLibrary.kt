package io.github.gladtbam.koi.server.jellyfin

import io.github.gladtbam.koi.core.model.AddedItem
import io.github.gladtbam.koi.core.model.HomeLibrary
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibrary
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.WatchHistoryPage
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.UUID
import org.jellyfin.sdk.api.client.extensions.userViewApi
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.api.ItemFilter
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.LocationType
import org.jellyfin.sdk.model.api.MediaType as JellyfinMediaType
import org.jellyfin.sdk.model.api.SortOrder

/** 首页、观看历史和屏保要的列表。 */
internal class JellyfinHomeLibrary(clients: JellyfinClients) :
    JellyfinLibraryPart(clients),
    HomeLibrary {

    override suspend fun libraries(session: Session): ServerResult<List<MediaLibrary>> = call(session) { api ->
        val views = api.userViewApi.getUserViews(userId = session.userUuid, includeHidden = false).content
        ServerResult.Success(views.items.map { it.toMediaLibrary(session.server.baseUrl) }.distinctBy { it.id })
    }

    override suspend fun resumeItems(session: Session, limit: Int): ServerResult<List<MediaItem>> =
        call(session) { api ->
            val result = api.cards(
                session,
                "/UserItems/Resume",
                ITEMS_CARD_QUERY + mapOf(
                    "limit" to limit,
                    "mediaTypes" to listOf(JellyfinMediaType.VIDEO),
                    "excludeActiveSessions" to false,
                    "enableTotalRecordCount" to false,
                ),
            )
            ServerResult.Success(result.items.toMediaItems(session.server.baseUrl))
        }

    override suspend fun nextUp(session: Session, limit: Int, since: Instant?): ServerResult<List<MediaItem>> =
        call(session) { api ->
            val result = api.cards(
                session,
                "/Shows/NextUp",
                CARD_QUERY + mapOf(
                    "limit" to limit,
                    "nextUpDateCutoff" to since?.truncatedTo(ChronoUnit.SECONDS)?.toString(),
                    "enableTotalRecordCount" to false,
                    // 看了一半的集已经在“继续观看”里，这里不重复
                    "enableResumable" to false,
                    "enableRewatching" to false,
                ),
            )
            ServerResult.Success(result.items.toMediaItems(session.server.baseUrl))
        }

    override suspend fun favorites(session: Session, limit: Int): ServerResult<List<MediaItem>> = call(session) { api ->
        val result = api.cards(
            session,
            "/Items",
            ITEMS_CARD_QUERY + mapOf(
                "recursive" to true,
                "includeItemTypes" to FAVORITE_TYPES,
                "filters" to listOf(ItemFilter.IS_FAVORITE),
                "sortBy" to listOf(ItemSortBy.SORT_NAME),
                "sortOrder" to listOf(SortOrder.ASCENDING),
                "limit" to limit,
                "enableTotalRecordCount" to false,
            ),
        )
        ServerResult.Success(result.items.toMediaItems(session.server.baseUrl))
    }

    override suspend fun suggestions(session: Session, limit: Int): ServerResult<List<MediaItem>> =
        call(session) { api ->
            val result = api.cards(
                session,
                "/Items/Suggestions",
                mapOf(
                    "type" to listOf(BaseItemKind.MOVIE, BaseItemKind.SERIES),
                    "limit" to limit,
                    "enableTotalRecordCount" to false,
                ),
            )
            ServerResult.Success(result.items.toMediaItems(session.server.baseUrl))
        }

    override suspend fun randomBackdrops(
        session: Session,
        limit: Int,
        libraryId: String?,
    ): ServerResult<List<MediaItem>> = call(session) { api ->
        val result = api.cards(
            session,
            "/Items",
            mapOf(
                "parentId" to libraryId?.let(UUID::fromString),
                "recursive" to true,
                "includeItemTypes" to BACKDROP_TYPES,
                "imageTypes" to listOf(ImageType.BACKDROP),
                "sortBy" to listOf(ItemSortBy.RANDOM),
                "limit" to limit,
                "enableUserData" to false,
                "enableImages" to true,
                "enableImageTypes" to listOf(ImageType.BACKDROP, ImageType.LOGO),
                "imageTypeLimit" to 1,
                "enableTotalRecordCount" to false,
            ),
        )
        ServerResult.Success(result.items.toMediaItems(session.server.baseUrl).filter { it.backdrop != null })
    }

    override suspend fun watchHistory(session: Session, startIndex: Int, limit: Int): ServerResult<WatchHistoryPage> =
        call(session) { api ->
            val result = api.cards(
                session,
                "/Items",
                ITEMS_CARD_QUERY + mapOf(
                    "recursive" to true,
                    "includeItemTypes" to listOf(
                        BaseItemKind.MOVIE,
                        BaseItemKind.EPISODE,
                        BaseItemKind.VIDEO,
                        BaseItemKind.MUSIC_VIDEO,
                    ),
                    "sortBy" to listOf(ItemSortBy.DATE_PLAYED),
                    "sortOrder" to listOf(SortOrder.DESCENDING),
                    "startIndex" to startIndex,
                    "limit" to limit,
                    // 服务器设了把电影合并成合集显示时，也要列出电影本身
                    "collapseBoxSetItems" to false,
                    "enableTotalRecordCount" to false,
                ),
            )
            val items = result.items.map { item ->
                item.toMediaItem(session.server.baseUrl) to item.userData?.lastPlayedDate?.atZone(
                    ZoneId.systemDefault(),
                )?.toInstant()
            }
            ServerResult.Success(WatchHistoryPage.of(items, startIndex, limit))
        }

    override suspend fun recentlyAdded(session: Session, limit: Int): ServerResult<List<AddedItem>> =
        call(session) { api ->
            val result = api.cards(
                session,
                "/Items",
                mapOf(
                    "recursive" to true,
                    "includeItemTypes" to listOf(BaseItemKind.MOVIE, BaseItemKind.EPISODE, BaseItemKind.VIDEO),
                    "filters" to listOf(ItemFilter.IS_UNPLAYED),
                    // 服务器按剧集资料补出来、没有文件的不算入库
                    "isMissing" to false,
                    "sortBy" to listOf(ItemSortBy.DATE_CREATED),
                    "sortOrder" to listOf(SortOrder.DESCENDING),
                    "limit" to limit,
                    "fields" to listOf(ItemFields.DATE_CREATED),
                    "enableUserData" to true,
                    "enableImages" to false,
                    "collapseBoxSetItems" to false,
                    "enableTotalRecordCount" to false,
                ),
            )
            ServerResult.Success(
                result.items.filterNot { it.locationType == LocationType.VIRTUAL }.mapNotNull { item ->
                    // SDK 把读不懂的时间当成 LocalDateTime.MIN，换算成毫秒会溢出
                    item.dateCreated?.takeIf { it.year > 0 }?.let {
                        AddedItem(
                            item.toMediaItem(session.server.baseUrl),
                            it.atZone(ZoneId.systemDefault()).toInstant(),
                        )
                    }
                },
            )
        }

    override suspend fun latestItems(
        session: Session,
        library: MediaLibrary,
        limit: Int,
    ): ServerResult<List<MediaItem>> = call(session) { api ->
        val items = api.cardList(
            session,
            "/Items/Latest",
            CARD_QUERY + mapOf("parentId" to library.id, "limit" to limit, "groupItems" to true),
        )
        ServerResult.Success(items.toMediaItems(session.server.baseUrl))
    }

    private companion object {
        /** 屏保轮流显示的类型。 */
        val BACKDROP_TYPES = listOf(BaseItemKind.MOVIE, BaseItemKind.SERIES)
    }
}

/** 首页“收藏”一行和它的完整列表列出的类型。 */
internal val FAVORITE_TYPES = listOf(
    BaseItemKind.MOVIE,
    BaseItemKind.SERIES,
    BaseItemKind.EPISODE,
    BaseItemKind.VIDEO,
    BaseItemKind.MUSIC_VIDEO,
    BaseItemKind.BOX_SET,
)
