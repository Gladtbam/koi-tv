package io.github.gladtbam.koi.server.jellyfin

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.PlaybackService
import io.github.gladtbam.koi.core.model.ServerAuthenticator

@Module
@InstallIn(SingletonComponent::class)
internal abstract class JellyfinModule {

    // 目前只支持 Jellyfin；加入 Emby 后改成按服务器类型选择
    @Binds
    abstract fun serverAuthenticator(impl: JellyfinAuthenticator): ServerAuthenticator

    @Binds
    abstract fun mediaLibraryService(impl: JellyfinLibraryService): MediaLibraryService

    @Binds
    abstract fun playbackService(impl: JellyfinPlaybackService): PlaybackService
}
