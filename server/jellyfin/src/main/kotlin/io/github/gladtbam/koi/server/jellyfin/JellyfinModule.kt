package io.github.gladtbam.koi.server.jellyfin

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoMap
import dagger.multibindings.StringKey
import io.github.gladtbam.koi.core.model.ClientSettingsService
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.PlaybackService
import io.github.gladtbam.koi.core.model.RemoteControlService
import io.github.gladtbam.koi.core.model.SyncPlayService
import io.github.gladtbam.koi.core.model.ServerAuthenticator

/** Jellyfin 的实现按服务器类型放进映射表，由应用按会话的服务器类型选用。键是 `ServerType.JELLYFIN.name`。 */
@Module
@InstallIn(SingletonComponent::class)
internal abstract class JellyfinModule {

    @Binds
    @IntoMap
    @StringKey("JELLYFIN")
    abstract fun serverAuthenticator(impl: JellyfinAuthenticator): ServerAuthenticator

    @Binds
    @IntoMap
    @StringKey("JELLYFIN")
    abstract fun mediaLibraryService(impl: JellyfinLibraryService): MediaLibraryService

    @Binds
    @IntoMap
    @StringKey("JELLYFIN")
    abstract fun playbackService(impl: JellyfinPlaybackService): PlaybackService

    @Binds
    @IntoMap
    @StringKey("JELLYFIN")
    abstract fun remoteControlService(impl: JellyfinRemoteControl): RemoteControlService

    @Binds
    @IntoMap
    @StringKey("JELLYFIN")
    abstract fun syncPlayService(impl: JellyfinSyncPlayService): SyncPlayService

    @Binds
    @IntoMap
    @StringKey("JELLYFIN")
    abstract fun clientSettingsService(impl: JellyfinClientSettings): ClientSettingsService
}
