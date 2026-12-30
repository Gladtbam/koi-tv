package io.github.gladtbam.koi.server.jellyfin

import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MissingEpisode
import io.github.gladtbam.koi.core.model.SeriesLibrary
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import java.util.UUID
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.LocationType
import org.jellyfin.sdk.model.api.SortOrder

/** 剧集的各季和各集。 */
internal class JellyfinSeriesLibrary(clients: JellyfinClients) :
    JellyfinLibraryPart(clients),
    SeriesLibrary {

    override suspend fun seasons(session: Session, seriesId: String): ServerResult<List<MediaItem>> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) { api ->
            val result =
                api.cards(
                    session,
                    "/Shows/$seriesId/Seasons",
                    CARD_QUERY + mapOf("fields" to listOf(ItemFields.OVERVIEW), "isMissing" to false),
                )
            ServerResult.Success(result.items.toMediaItems(session.server.baseUrl))
        }

    override suspend fun episodes(session: Session, seriesId: String, seasonId: String): ServerResult<List<MediaItem>> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) { api ->
            val result = api.cards(
                session,
                "/Shows/$seriesId/Episodes",
                CARD_QUERY + mapOf(
                    "seasonId" to seasonId,
                    "fields" to listOf(ItemFields.OVERVIEW),
                    "isMissing" to false,
                ),
            )
            ServerResult.Success(result.items.toMediaItems(session.server.baseUrl))
        }

    override suspend fun missingEpisodes(session: Session, seriesId: String): ServerResult<List<MissingEpisode>> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) { api ->
            // /Shows/{id}/Episodes 只在这个用户自己打开了“显示缺失的单集”时才给。按 locationTypes 查没有文件的不看那个开关，
            // 但只在问某一季时有用，问整部剧时服务器不理会它。整季都没有文件的季也要这样另外查
            val virtual = mapOf("locationTypes" to listOf(LocationType.VIRTUAL), "enableTotalRecordCount" to false)
            val bare = mapOf("enableUserData" to false, "enableImages" to false)
            val seasonIds = coroutineScope {
                val real = async { api.cards(session, "/Shows/$seriesId/Seasons", bare + ("isMissing" to false)) }
                val missing = async {
                    api.cards(
                        session,
                        "/Items",
                        bare + virtual + mapOf(
                            "parentId" to seriesId,
                            "includeItemTypes" to listOf(BaseItemKind.SEASON),
                        ),
                    )
                }
                (real.await().items + missing.await().items).map { it.id }.distinct()
            }
            val parallel = Semaphore(MISSING_PARALLEL)
            val episodes = coroutineScope {
                seasonIds.map { seasonId ->
                    async {
                        parallel.withPermit {
                            api.cards(
                                session,
                                "/Items",
                                ITEMS_CARD_QUERY + virtual + mapOf(
                                    "parentId" to seasonId,
                                    "recursive" to true,
                                    "includeItemTypes" to listOf(BaseItemKind.EPISODE),
                                    "fields" to listOf(ItemFields.OVERVIEW),
                                ),
                            )
                        }
                    }
                }.awaitAll().flatMap { it.items }
            }
            ServerResult.Success(
                episodes
                    .filter { it.locationType == LocationType.VIRTUAL }
                    .map { it.toMissingEpisode(session.server.baseUrl) }
                    .distinctBy { it.item.id },
            )
        }

    override suspend fun nextEpisode(session: Session, seriesId: String, episodeId: String): ServerResult<MediaItem?> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) { api ->
            // 从这一集开始列出整部剧的单集，第二项就是下一集
            val result = api.cards(
                session,
                "/Shows/$seriesId/Episodes",
                CARD_QUERY + mapOf("startItemId" to episodeId, "isMissing" to false, "limit" to 2),
            )
            val current = UUID.fromString(episodeId)
            val next = result.items.dropWhile { it.id != current }.getOrNull(1)
            ServerResult.Success(next?.toMediaItem(session.server.baseUrl))
        }

    override suspend fun previousEpisode(
        session: Session,
        seriesId: String,
        episodeId: String,
    ): ServerResult<MediaItem?> = call(session, notFound = ServerError.ITEM_NOT_FOUND) { api ->
        // 服务器只能从某一集往后列，往前找要列出整部剧的单集：只要 id，不带图片和观看状态，再单独取前一集
        val all = api.cards(
            session,
            "/Shows/$seriesId/Episodes",
            mapOf("isMissing" to false, "enableImages" to false, "enableUserData" to false),
        )
        val previousId = itemBefore(all.items.map { it.id }, UUID.fromString(episodeId))
            ?: return@call ServerResult.Success(null)
        val result =
            api.cards(
                session,
                "/Items",
                ITEMS_CARD_QUERY + mapOf("ids" to listOf(previousId), "enableTotalRecordCount" to false),
            )
        ServerResult.Success(result.items.firstOrNull()?.toMediaItem(session.server.baseUrl))
    }

    override suspend fun seriesNextUp(session: Session, seriesId: String): ServerResult<MediaItem?> =
        call(session) { api ->
            // Jellyfin 的“接下来”只按看完的集往后推：一集都没看完时总是第一集，
            // 哪怕刚看了一半第 2 季第 11 集。所以先看最近一次看的是哪一集，没看完就接着看它
            val lastPlayed = api.cards(
                session,
                "/Items",
                ITEMS_CARD_QUERY + mapOf(
                    "parentId" to seriesId,
                    "recursive" to true,
                    "includeItemTypes" to listOf(BaseItemKind.EPISODE),
                    "sortBy" to listOf(ItemSortBy.DATE_PLAYED),
                    "sortOrder" to listOf(SortOrder.DESCENDING),
                    "limit" to 1,
                    "enableTotalRecordCount" to false,
                ),
            ).items.firstOrNull()?.toMediaItem(session.server.baseUrl)
            if (lastPlayed?.resumePositionMillis != null) return@call ServerResult.Success(lastPlayed)

            val result = api.cards(
                session,
                "/Shows/NextUp",
                CARD_QUERY + mapOf(
                    "seriesId" to seriesId,
                    "limit" to 1,
                    "enableTotalRecordCount" to false,
                    "enableResumable" to true,
                    "enableRewatching" to false,
                ),
            )
            ServerResult.Success(result.items.firstOrNull()?.toMediaItem(session.server.baseUrl))
        }

    private companion object {
        /** 查缺失的集时同时问几季。 */
        const val MISSING_PARALLEL = 4
    }
}
