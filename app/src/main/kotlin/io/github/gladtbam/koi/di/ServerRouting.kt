package io.github.gladtbam.koi.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import io.github.gladtbam.koi.core.model.AccountInfo
import io.github.gladtbam.koi.core.model.AddressCheck
import io.github.gladtbam.koi.core.model.ClientSettings
import io.github.gladtbam.koi.core.model.ClientSettingsService
import io.github.gladtbam.koi.core.model.DiscoveredServer
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.MediaSegment
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.OtherDevice
import io.github.gladtbam.koi.core.model.PlaybackReport
import io.github.gladtbam.koi.core.model.PlaybackService
import io.github.gladtbam.koi.core.model.PlaybackSource
import io.github.gladtbam.koi.core.model.PlayingElsewhere
import io.github.gladtbam.koi.core.model.QuickConnectState
import io.github.gladtbam.koi.core.model.RemoteCommand
import io.github.gladtbam.koi.core.model.RemoteControlService
import io.github.gladtbam.koi.core.model.RemoteFile
import io.github.gladtbam.koi.core.model.RemoteFont
import io.github.gladtbam.koi.core.model.RemoteSubtitle
import io.github.gladtbam.koi.core.model.ServerAuthenticator
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerMessage
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.SyncPlayService
import io.github.gladtbam.koi.core.model.TranscodeRequest
import io.github.gladtbam.koi.core.model.TrickplayInfo
import java.time.Instant
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filterNot
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.merge

/*
 * 界面只认 core:model 里的服务器接口（登录、媒体库、播放、遥控、一起看、存在服务器上的设置）。Jellyfin 和 Emby 各自把实现按服务器类型放进映射表，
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

    @Binds
    abstract fun syncPlayService(impl: RoutingSyncPlayService): SyncPlayService

    @Binds
    abstract fun clientSettingsService(impl: RoutingClientSettingsService): ClientSettingsService
}

/**
 * [type] 服务器的实现。用到哪种才创建哪种（都是单例，只创建一次）：创建要连带准备好网络库，
 * 不能在启动时、在主线程上把两种都做一遍，大多数人也只用一种。
 */
internal fun <T> Map<String, Provider<T>>.of(type: ServerType): T =
    get(type.name)?.get() ?: error("没有 ${type.name} 服务器的实现")

/** 地址的主机前面带着 `用户名@`。不解析：几种网址解析认的写法不一样，认不出的正好会漏掉。 */
private fun hasLogin(address: String): Boolean = '@' in address.substringAfter("://").substringBefore('/')

/**
 * 连接时先按 Jellyfin 试，地址上不是 Jellyfin（或者版本对不上，Emby 的版本号会被当成太旧的 Jellyfin）
 * 再按 Emby 试。两个都不行时报 Jellyfin 的原因，除非 Emby 认出了服务器、只是版本太旧。
 */
@Singleton
internal class RoutingServerAuthenticator @Inject constructor(
    private val servers: Map<String, @JvmSuppressWildcards Provider<ServerAuthenticator>>,
) : ServerAuthenticator {
    /**
     * 同时在局域网里找 Jellyfin 和 Emby；同一台服务器可能两种广播都回应，只列一次。地址不同的都列出来，由登录页分辨。
     * 地址里带着用户名的不要：`http://192.168.1.5@192.168.1.66` 连的是 .66，给用户看时会认错。
     */
    override fun discoverLocalServers(): Flow<DiscoveredServer> = flow {
        val seen = mutableSetOf<Pair<String, String>>()
        merge(*ServerType.entries.map { servers.of(it).discoverLocalServers() }.toTypedArray())
            .filterNot { hasLogin(it.address) }
            .collect { if (seen.add(it.id to it.address)) emit(it) }
    }

    override suspend fun connect(address: String): ServerResult<ServerInfo> {
        val jellyfin = servers.of(ServerType.JELLYFIN).connect(address)
        if (jellyfin !is ServerResult.Failure || !jellyfin.error.mayBeEmby) return jellyfin
        val emby = servers.of(ServerType.EMBY).connect(address)
        return when {
            emby is ServerResult.Success -> emby
            emby is ServerResult.Failure && emby.error == ServerError.UNSUPPORTED_VERSION -> emby
            else -> jellyfin
        }
    }

    override suspend fun checkAddress(server: ServerInfo, address: String): AddressCheck =
        servers.of(server.type).checkAddress(server, address)

    override suspend fun authenticateByName(
        server: ServerInfo,
        username: String,
        password: String,
    ): ServerResult<Session> = servers.of(server.type).authenticateByName(server, username, password)

    override suspend fun isQuickConnectEnabled(server: ServerInfo): Boolean =
        servers.of(server.type).isQuickConnectEnabled(server)

    override fun quickConnect(server: ServerInfo): Flow<QuickConnectState> =
        servers.of(server.type).quickConnect(server)

    override suspend fun approveQuickConnect(session: Session, code: String): ServerResult<Boolean> =
        servers.of(session.server.type).approveQuickConnect(session, code)

    override suspend fun logout(session: Session) = servers.of(session.server.type).logout(session)

    /** 地址本身没写错就再按 Emby 试一次：两家试的端口和路径不完全一样，也有只接受其中一种的反向代理。 */
    private val ServerError.mayBeEmby: Boolean
        get() = isUnreachable || this == ServerError.NOT_A_SERVER || this == ServerError.UNSUPPORTED_VERSION ||
            this == ServerError.SECURE_CONNECTION_FAILED
}

@Singleton
internal class RoutingPlaybackService @Inject constructor(
    private val services: Map<String, @JvmSuppressWildcards Provider<PlaybackService>>,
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

    override suspend fun account(session: Session): ServerResult<AccountInfo> = of(session).account(session)

    override suspend fun fallbackFonts(session: Session): ServerResult<List<RemoteFont>> =
        of(session).fallbackFonts(session)

    override fun fallbackFontFile(session: Session, name: String): RemoteFile =
        of(session).fallbackFontFile(session, name)

    override fun bitrateTestFile(session: Session, sizeBytes: Int): RemoteFile =
        of(session).bitrateTestFile(session, sizeBytes)

    override suspend fun stopTranscode(session: Session, playSessionId: String): ServerResult<Unit> =
        of(session).stopTranscode(session, playSessionId)

    override suspend fun reportStart(session: Session, report: PlaybackReport): ServerResult<Unit> =
        of(session).reportStart(session, report)

    override suspend fun reportProgress(session: Session, report: PlaybackReport): ServerResult<Unit> =
        of(session).reportProgress(session, report)

    override suspend fun reportStopped(session: Session, report: PlaybackReport): ServerResult<Unit> =
        of(session).reportStopped(session, report)

    override suspend fun lastPlayed(session: Session, itemId: String): ServerResult<Instant?> =
        of(session).lastPlayed(session, itemId)

    override suspend fun uploadDiagnostics(session: Session, report: String): ServerResult<String> =
        of(session).uploadDiagnostics(session, report)

    override suspend fun mediaSegments(session: Session, itemId: String): ServerResult<List<MediaSegment>> =
        of(session).mediaSegments(session, itemId)

    override suspend fun trickplay(session: Session, itemId: String): ServerResult<List<TrickplayInfo>> =
        of(session).trickplay(session, itemId)

    override suspend fun trickplayTile(
        session: Session,
        itemId: String,
        mediaSourceId: String,
        width: Int,
        index: Int,
    ): ServerResult<ByteArray> = of(session).trickplayTile(session, itemId, mediaSourceId, width, index)

    override suspend fun searchRemoteSubtitles(
        session: Session,
        itemId: String,
        version: MediaVersion,
        language: String,
    ): ServerResult<List<RemoteSubtitle>> = of(session).searchRemoteSubtitles(session, itemId, version, language)

    override suspend fun downloadRemoteSubtitle(
        session: Session,
        itemId: String,
        version: MediaVersion,
        subtitleId: String,
    ): ServerResult<Int?> = of(session).downloadRemoteSubtitle(session, itemId, version, subtitleId)
}

@Singleton
internal class RoutingRemoteControlService @Inject constructor(
    private val servers: Map<String, @JvmSuppressWildcards Provider<RemoteControlService>>,
) : RemoteControlService {
    private fun of(session: Session) = servers.of(session.server.type)

    override fun messages(session: Session): Flow<ServerMessage> = of(session).messages(session)

    override suspend fun playingElsewhere(session: Session) = of(session).playingElsewhere(session)

    override suspend fun stopElsewhere(session: Session, playing: PlayingElsewhere) =
        of(session).stopElsewhere(session, playing)

    override suspend fun otherDevices(session: Session) = of(session).otherDevices(session)

    override suspend fun playOn(session: Session, device: OtherDevice, play: RemoteCommand.Play) =
        of(session).playOn(session, device, play)
}

@Singleton
internal class RoutingSyncPlayService @Inject constructor(
    private val servers: Map<String, @JvmSuppressWildcards Provider<SyncPlayService>>,
) : SyncPlayService {
    private fun of(session: Session) = servers.of(session.server.type)

    override suspend fun groups(session: Session) = of(session).groups(session)

    override suspend fun createGroup(session: Session, name: String) = of(session).createGroup(session, name)

    override suspend fun joinGroup(session: Session, groupId: String) = of(session).joinGroup(session, groupId)

    override suspend fun leaveGroup(session: Session) = of(session).leaveGroup(session)

    override suspend fun play(session: Session, itemId: String, startPositionMillis: Long) =
        of(session).play(session, itemId, startPositionMillis)

    override suspend fun pause(session: Session) = of(session).pause(session)

    override suspend fun unpause(session: Session) = of(session).unpause(session)

    override suspend fun seek(session: Session, positionMillis: Long) = of(session).seek(session, positionMillis)

    override suspend fun nextItem(session: Session, playlistItemId: String) =
        of(session).nextItem(session, playlistItemId)

    override suspend fun previousItem(session: Session, playlistItemId: String) =
        of(session).previousItem(session, playlistItemId)

    override suspend fun buffering(
        session: Session,
        at: Instant,
        positionMillis: Long,
        isPlaying: Boolean,
        playlistItemId: String,
    ) = of(session).buffering(session, at, positionMillis, isPlaying, playlistItemId)

    override suspend fun ready(
        session: Session,
        at: Instant,
        positionMillis: Long,
        isPlaying: Boolean,
        playlistItemId: String,
    ) = of(session).ready(session, at, positionMillis, isPlaying, playlistItemId)

    override suspend fun ping(session: Session, pingMillis: Long) = of(session).ping(session, pingMillis)

    override suspend fun setIgnoreWait(session: Session, ignore: Boolean) = of(session).setIgnoreWait(session, ignore)

    override suspend fun serverClock(session: Session) = of(session).serverClock(session)

    override fun events(session: Session) = of(session).events(session)
}

@Singleton
internal class RoutingClientSettingsService @Inject constructor(
    private val servers: Map<String, @JvmSuppressWildcards Provider<ClientSettingsService>>,
) : ClientSettingsService {
    override suspend fun read(session: Session) = servers.of(session.server.type).read(session)

    override suspend fun save(session: Session, read: ClientSettings, changes: Map<String, String?>) =
        servers.of(session.server.type).save(session, read, changes)
}
