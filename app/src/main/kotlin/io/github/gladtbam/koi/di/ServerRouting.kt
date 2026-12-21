package io.github.gladtbam.koi.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import io.github.gladtbam.koi.core.model.BrowseFilter
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.BrowseName
import io.github.gladtbam.koi.core.model.BrowseSort
import io.github.gladtbam.koi.core.model.DiscoveredServer
import io.github.gladtbam.koi.core.model.Genre
import io.github.gladtbam.koi.core.model.ItemDetail
import io.github.gladtbam.koi.core.model.ItemPage
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibrary
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.MediaSegment
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.PersonDetail
import io.github.gladtbam.koi.core.model.PlaybackPermissions
import io.github.gladtbam.koi.core.model.PlaybackReport
import io.github.gladtbam.koi.core.model.PlaybackService
import io.github.gladtbam.koi.core.model.PlaybackSource
import io.github.gladtbam.koi.core.model.QuickConnectState
import io.github.gladtbam.koi.core.model.RemoteCommand
import io.github.gladtbam.koi.core.model.RemoteControlService
import io.github.gladtbam.koi.core.model.RemoteFile
import io.github.gladtbam.koi.core.model.RemoteFont
import io.github.gladtbam.koi.core.model.SearchCategory
import io.github.gladtbam.koi.core.model.SearchName
import io.github.gladtbam.koi.core.model.ServerAuthenticator
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.TranscodeRequest
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.merge

/*
 * 界面只认 core:model 里的三个接口。Jellyfin 和 Emby 各自把实现按服务器类型放进映射表，
 * 这里按会话里记下的服务器类型选用。
 */

@Module
@InstallIn(SingletonComponent::class)
internal abstract class ServerRoutingModule {

    @Binds
    abstract fun serverAuthenticator(impl: RoutingServerAuthenticator): ServerAuthenticator

    @Binds
    abstract fun mediaLibraryService(impl: RoutingMediaLibraryService): MediaLibraryService

    @Binds
    abstract fun playbackService(impl: RoutingPlaybackService): PlaybackService

    @Binds
    abstract fun remoteControlService(impl: RoutingRemoteControlService): RemoteControlService
}

private fun <T> Map<String, T>.of(type: ServerType): T =
    get(type.name) ?: error("没有 ${type.name} 服务器的实现")

/**
 * 连接时先按 Jellyfin 试，地址上不是 Jellyfin（或者版本对不上，Emby 的版本号会被当成太旧的 Jellyfin）
 * 再按 Emby 试。两个都不行时报 Jellyfin 的原因，除非 Emby 认出了服务器、只是版本太旧。
 */
@Singleton
internal class RoutingServerAuthenticator @Inject constructor(
    private val servers: Map<String, @JvmSuppressWildcards ServerAuthenticator>,
) : ServerAuthenticator {

    /** 同时在局域网里找 Jellyfin 和 Emby；同一台服务器可能两种广播都回应，只列一次。 */
    override fun discoverLocalServers(): Flow<DiscoveredServer> = flow {
        val seen = mutableSetOf<String>()
        merge(*ServerType.entries.mapNotNull { servers[it.name]?.discoverLocalServers() }.toTypedArray())
            .collect { if (seen.add(it.id)) emit(it) }
    }

    override suspend fun connect(address: String): ServerResult<ServerInfo> {
        val jellyfin = servers.of(ServerType.JELLYFIN).connect(address)
        if (jellyfin !is ServerResult.Failure || jellyfin.error !in TRY_EMBY_AFTER) return jellyfin
        val emby = servers.of(ServerType.EMBY).connect(address)
        return when {
            emby is ServerResult.Success -> emby
            emby is ServerResult.Failure && emby.error == ServerError.UNSUPPORTED_VERSION -> emby
            else -> jellyfin
        }
    }

    override suspend fun authenticateByName(server: ServerInfo, username: String, password: String): ServerResult<Session> =
        servers.of(server.type).authenticateByName(server, username, password)

    override suspend fun isQuickConnectEnabled(server: ServerInfo): Boolean =
        servers.of(server.type).isQuickConnectEnabled(server)

    override fun quickConnect(server: ServerInfo): Flow<QuickConnectState> = servers.of(server.type).quickConnect(server)

    override suspend fun logout(session: Session) = servers.of(session.server.type).logout(session)

    private companion object {
        val TRY_EMBY_AFTER = setOf(ServerError.NOT_A_SERVER, ServerError.UNSUPPORTED_VERSION)
    }
}

@Singleton
internal class RoutingMediaLibraryService @Inject constructor(
    private val services: Map<String, @JvmSuppressWildcards MediaLibraryService>,
) : MediaLibraryService {

    private fun of(session: Session) = services.of(session.server.type)

    override suspend fun libraries(session: Session): ServerResult<List<MediaLibrary>> = of(session).libraries(session)

    override suspend fun resumeItems(session: Session, limit: Int): ServerResult<List<MediaItem>> =
        of(session).resumeItems(session, limit)

    override suspend fun nextUp(session: Session, limit: Int): ServerResult<List<MediaItem>> = of(session).nextUp(session, limit)

    override suspend fun favorites(session: Session, limit: Int): ServerResult<List<MediaItem>> =
        of(session).favorites(session, limit)

    override suspend fun setFavorite(session: Session, itemId: String, favorite: Boolean): ServerResult<Unit> =
        of(session).setFavorite(session, itemId, favorite)

    override suspend fun setPlayed(session: Session, itemId: String, played: Boolean): ServerResult<Unit> =
        of(session).setPlayed(session, itemId, played)

    override suspend fun browse(
        session: Session,
        parentId: String,
        kind: BrowseKind,
        sort: BrowseSort,
        filter: BrowseFilter,
        startIndex: Int,
        limit: Int,
    ): ServerResult<ItemPage> = of(session).browse(session, parentId, kind, sort, filter, startIndex, limit)

    override suspend fun browseNames(
        session: Session,
        parentId: String,
        kind: BrowseKind,
        sort: BrowseSort,
        filter: BrowseFilter,
    ): ServerResult<List<BrowseName>> = of(session).browseNames(session, parentId, kind, sort, filter)

    override suspend fun genres(session: Session, parentId: String, kind: BrowseKind): ServerResult<List<Genre>> =
        of(session).genres(session, parentId, kind)

    override suspend fun latestItems(session: Session, library: MediaLibrary, limit: Int): ServerResult<List<MediaItem>> =
        of(session).latestItems(session, library, limit)

    override suspend fun itemDetail(session: Session, itemId: String): ServerResult<ItemDetail> =
        of(session).itemDetail(session, itemId)

    override suspend fun seasons(session: Session, seriesId: String): ServerResult<List<MediaItem>> =
        of(session).seasons(session, seriesId)

    override suspend fun episodes(session: Session, seriesId: String, seasonId: String): ServerResult<List<MediaItem>> =
        of(session).episodes(session, seriesId, seasonId)

    override suspend fun seriesNextUp(session: Session, seriesId: String): ServerResult<MediaItem?> =
        of(session).seriesNextUp(session, seriesId)

    override suspend fun nextEpisode(session: Session, seriesId: String, episodeId: String): ServerResult<MediaItem?> =
        of(session).nextEpisode(session, seriesId, episodeId)

    override suspend fun previousEpisode(session: Session, seriesId: String, episodeId: String): ServerResult<MediaItem?> =
        of(session).previousEpisode(session, seriesId, episodeId)

    override suspend fun search(
        session: Session,
        query: String,
        category: SearchCategory,
        limit: Int,
    ): ServerResult<List<MediaItem>> = of(session).search(session, query, category, limit)

    override suspend fun searchNames(session: Session): ServerResult<List<SearchName>> = of(session).searchNames(session)

    override suspend fun itemsByIds(session: Session, ids: List<String>): ServerResult<List<MediaItem>> =
        of(session).itemsByIds(session, ids)

    override suspend fun person(session: Session, personId: String): ServerResult<PersonDetail> =
        of(session).person(session, personId)

    override suspend fun personItems(session: Session, personId: String, limit: Int): ServerResult<List<MediaItem>> =
        of(session).personItems(session, personId, limit)

    override suspend fun collections(session: Session): ServerResult<List<MediaItem>> = of(session).collections(session)

    override suspend fun collectionItemIds(session: Session, collectionId: String): ServerResult<List<String>> =
        of(session).collectionItemIds(session, collectionId)

    override suspend fun similarItems(session: Session, itemId: String, limit: Int): ServerResult<List<MediaItem>> =
        of(session).similarItems(session, itemId, limit)

    override suspend fun extras(session: Session, itemId: String): ServerResult<List<MediaItem>> =
        of(session).extras(session, itemId)
}

@Singleton
internal class RoutingPlaybackService @Inject constructor(
    private val services: Map<String, @JvmSuppressWildcards PlaybackService>,
) : PlaybackService {

    private fun of(session: Session) = services.of(session.server.type)

    override fun directPlaySource(session: Session, itemId: String, version: MediaVersion): PlaybackSource =
        of(session).directPlaySource(session, itemId, version)

    override suspend fun transcodeSource(
        session: Session,
        itemId: String,
        version: MediaVersion,
        request: TranscodeRequest,
    ): ServerResult<PlaybackSource> = of(session).transcodeSource(session, itemId, version, request)

    override suspend fun playbackPermissions(session: Session): ServerResult<PlaybackPermissions> =
        of(session).playbackPermissions(session)

    override suspend fun fallbackFonts(session: Session): ServerResult<List<RemoteFont>> = of(session).fallbackFonts(session)

    override fun fallbackFontFile(session: Session, name: String): RemoteFile = of(session).fallbackFontFile(session, name)

    override fun bitrateTestFile(session: Session, sizeBytes: Int): RemoteFile = of(session).bitrateTestFile(session, sizeBytes)

    override suspend fun stopTranscode(session: Session, playSessionId: String): ServerResult<Unit> =
        of(session).stopTranscode(session, playSessionId)

    override suspend fun reportStart(session: Session, report: PlaybackReport): ServerResult<Unit> =
        of(session).reportStart(session, report)

    override suspend fun reportProgress(session: Session, report: PlaybackReport): ServerResult<Unit> =
        of(session).reportProgress(session, report)

    override suspend fun reportStopped(session: Session, report: PlaybackReport): ServerResult<Unit> =
        of(session).reportStopped(session, report)

    override suspend fun uploadDiagnostics(session: Session, report: String): ServerResult<String> =
        of(session).uploadDiagnostics(session, report)

    override suspend fun mediaSegments(session: Session, itemId: String): ServerResult<List<MediaSegment>> =
        of(session).mediaSegments(session, itemId)

    override suspend fun trickplayTile(
        session: Session,
        itemId: String,
        mediaSourceId: String,
        width: Int,
        index: Int,
    ): ServerResult<ByteArray> = of(session).trickplayTile(session, itemId, mediaSourceId, width, index)
}

@Singleton
internal class RoutingRemoteControlService @Inject constructor(
    private val servers: Map<String, @JvmSuppressWildcards RemoteControlService>,
) : RemoteControlService {
    override fun commands(session: Session): Flow<RemoteCommand> = servers.of(session.server.type).commands(session)
}
