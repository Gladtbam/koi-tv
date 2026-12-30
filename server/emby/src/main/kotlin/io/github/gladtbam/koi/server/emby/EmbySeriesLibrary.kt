package io.github.gladtbam.koi.server.emby

import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MissingEpisode
import io.github.gladtbam.koi.core.model.SeriesLibrary
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.server.common.urlEncode
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/** 剧集的各季和各集。 */
internal class EmbySeriesLibrary(http: EmbyHttp) :
    EmbyLibraryPart(http),
    SeriesLibrary {

    override suspend fun seasons(session: Session, seriesId: String): ServerResult<List<MediaItem>> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) {
            val result = items(
                session,
                "/Shows/${urlEncode(seriesId)}/Seasons",
                CARD_QUERY + mapOf("UserId" to session.userId, "Fields" to "$CARD_FIELDS,ChildCount,Overview"),
            )
            ServerResult.Success(
                result.items.filterNot { it.isEmptyVirtualSeason }.toMediaItems(session.server.baseUrl),
            )
        }

    override suspend fun episodes(session: Session, seriesId: String, seasonId: String): ServerResult<List<MediaItem>> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) {
            val result = items(
                session,
                "/Shows/${urlEncode(seriesId)}/Episodes",
                CARD_QUERY + mapOf(
                    "UserId" to session.userId,
                    "SeasonId" to seasonId,
                    "Fields" to "$CARD_FIELDS,Overview",
                ),
            )
            ServerResult.Success(result.items.filterNot { it.isVirtual }.toMediaItems(session.server.baseUrl))
        }

    override suspend fun missingEpisodes(session: Session, seriesId: String): ServerResult<List<MissingEpisode>> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) {
            // /Shows/{id}/Episodes 只在这个用户自己打开了“显示缺失的单集”时才给。这两个接口不看那个开关，一个给播过的，一个给还没播的
            val query = CARD_QUERY + mapOf(
                "UserId" to session.userId,
                "ParentId" to seriesId,
                "Limit" to MISSING_LIMIT,
                "Fields" to "$CARD_FIELDS,Overview,PremiereDate",
            )
            val episodes = coroutineScope {
                listOf("/Shows/Missing", "/Shows/Upcoming").map { path ->
                    async { items(session, path, query).items }
                }.awaitAll().flatten()
            }
            ServerResult.Success(
                episodes.filter { it.isVirtual }.map { it.toMissingEpisode(session.server.baseUrl) }
                    .distinctBy { it.item.id },
            )
        }

    override suspend fun nextEpisode(session: Session, seriesId: String, episodeId: String): ServerResult<MediaItem?> =
        call(session, notFound = ServerError.ITEM_NOT_FOUND) {
            // 从这一集开始列出整部剧的单集，后面第一个有文件的就是下一集
            suspend fun following(limit: Int) = items(
                session,
                "/Shows/${urlEncode(seriesId)}/Episodes",
                CARD_QUERY + mapOf("UserId" to session.userId, "StartItemId" to episodeId, "Limit" to limit),
            ).items.dropWhile { it.id != episodeId }

            fun List<BaseItemDto>.next() = drop(1).firstOrNull { !it.isVirtual }
            val near = following(NEXT_EPISODE_LOOKAHEAD)
            // 后面一连好几集都没有文件时往后多看一些，不然会当成最后一集
            val next = near.next() ?: if (near.size < NEXT_EPISODE_LOOKAHEAD) null else following(MISSING_LIMIT).next()
            ServerResult.Success(next?.toMediaItem(session.server.baseUrl))
        }

    override suspend fun previousEpisode(
        session: Session,
        seriesId: String,
        episodeId: String,
    ): ServerResult<MediaItem?> = call(session, notFound = ServerError.ITEM_NOT_FOUND) {
        // 服务器只能从某一集往后列，往前找要列出整部剧的单集：不带图片和观看状态，再单独取前一集
        val all = items(
            session,
            "/Shows/${urlEncode(seriesId)}/Episodes",
            mapOf("UserId" to session.userId, "EnableImages" to false, "EnableUserData" to false),
        )
        val previousId = playableBefore(all.items, episodeId)?.id ?: return@call ServerResult.Success(null)
        val result = items(
            session,
            "/Users/${urlEncode(session.userId)}/Items",
            CARD_QUERY + mapOf("Ids" to previousId, "EnableTotalRecordCount" to false),
        )
        ServerResult.Success(result.items.firstOrNull()?.toMediaItem(session.server.baseUrl))
    }

    override suspend fun seriesNextUp(session: Session, seriesId: String): ServerResult<MediaItem?> = call(session) {
        // “接下来”只按看完的集往后推，刚看了一半的那集不算。先看最近一次看的是哪一集，没看完就接着看它
        val lastPlayed = items(
            session,
            "/Users/${urlEncode(session.userId)}/Items",
            CARD_QUERY + mapOf(
                "ParentId" to seriesId,
                "Recursive" to true,
                "IncludeItemTypes" to "Episode",
                "SortBy" to "DatePlayed",
                "SortOrder" to "Descending",
                "Limit" to 1,
            ),
        ).items.firstOrNull()?.toMediaItem(session.server.baseUrl)
        if (lastPlayed?.resumePositionMillis != null) return@call ServerResult.Success(lastPlayed)

        val result =
            items(
                session,
                "/Shows/NextUp",
                CARD_QUERY + mapOf("UserId" to session.userId, "SeriesId" to seriesId, "Limit" to 1),
            )
        ServerResult.Success(result.items.firstOrNull()?.toMediaItem(session.server.baseUrl))
    }

    private companion object {
        /** 一部剧最多列这么多缺失的集。 */
        const val MISSING_LIMIT = 500

        /** 找下一集时往后看几集，跳过中间缺文件的集。 */
        const val NEXT_EPISODE_LOOKAHEAD = 6
    }
}
