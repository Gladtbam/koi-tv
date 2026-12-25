package io.github.gladtbam.koi.server.emby

import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoMap
import dagger.multibindings.StringKey
import io.github.gladtbam.koi.core.model.ClientSettingsService
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.PlaybackService
import io.github.gladtbam.koi.core.model.RemoteControlService
import io.github.gladtbam.koi.core.model.ServerAuthenticator
import io.github.gladtbam.koi.core.model.ServerHeaders
import io.github.gladtbam.koi.core.model.ServerTls
import io.github.gladtbam.koi.core.model.SyncPlayService
import io.github.gladtbam.koi.server.common.forServer
import io.github.gladtbam.koi.server.common.forServerSocket
import java.util.concurrent.TimeUnit
import javax.inject.Singleton
import okhttp3.OkHttpClient

/** Emby 的实现按服务器类型放进映射表，由应用按会话的服务器类型选用。键是 `ServerType.EMBY.name`。 */
@Module
@InstallIn(SingletonComponent::class)
internal abstract class EmbyModule {

    @Binds
    @IntoMap
    @StringKey("EMBY")
    abstract fun serverAuthenticator(impl: EmbyAuthenticator): ServerAuthenticator

    @Binds
    @IntoMap
    @StringKey("EMBY")
    abstract fun mediaLibraryService(impl: EmbyLibraryService): MediaLibraryService

    @Binds
    @IntoMap
    @StringKey("EMBY")
    abstract fun playbackService(impl: EmbyPlaybackService): PlaybackService

    @Binds
    @IntoMap
    @StringKey("EMBY")
    abstract fun remoteControlService(impl: EmbyRemoteControl): RemoteControlService

    @Binds
    @IntoMap
    @StringKey("EMBY")
    abstract fun syncPlayService(impl: EmbySyncPlayService): SyncPlayService

    @Binds
    @IntoMap
    @StringKey("EMBY")
    abstract fun clientSettingsService(impl: EmbyClientSettings): ClientSettingsService

    companion object {
        private const val CONNECT_TIMEOUT_SECONDS = 10L
        private const val READ_TIMEOUT_SECONDS = 30L

        @Provides
        @Singleton
        fun http(info: EmbyClientInfo, tls: ServerTls, headers: ServerHeaders): EmbyHttp = EmbyHttp(
            client = OkHttpClient.Builder()
                .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .forServer(tls, headers)
                .build(),
            // 连接后没有读超时，靠心跳发现断线
            socketClient = OkHttpClient.Builder()
                .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .readTimeout(0, TimeUnit.SECONDS)
                .forServerSocket(tls, headers)
                .build(),
            info = info,
        )
    }
}
