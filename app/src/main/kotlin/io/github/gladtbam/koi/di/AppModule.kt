package io.github.gladtbam.koi.di

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.github.gladtbam.koi.BuildConfig
import io.github.gladtbam.koi.core.data.ApplicationScope
import io.github.gladtbam.koi.core.data.PlaybackSettingsRepository
import io.github.gladtbam.koi.player.engine.DeviceTier
import io.github.gladtbam.koi.player.engine.KoiPlayerFactory
import io.github.gladtbam.koi.server.emby.EmbyClientInfo
import io.github.gladtbam.koi.server.jellyfin.KoiJellyfin
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import org.jellyfin.sdk.Jellyfin

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun deviceTier(@ApplicationContext context: Context): DeviceTier = DeviceTier.detect(context)

    @Provides
    @Singleton
    fun playerFactory(
        @ApplicationContext context: Context,
        deviceTier: DeviceTier,
        playbackSettings: PlaybackSettingsRepository,
        @ApplicationScope scope: CoroutineScope,
    ): KoiPlayerFactory {
        // 判断能不能直接播放时同步读，所以先读进内存
        val slowSoftwareDecoding = playbackSettings.settings
            .map { it.slowSoftwareDecoding }
            .stateIn(scope, SharingStarted.Eagerly, emptySet())
        return KoiPlayerFactory(context, deviceTier) { slowSoftwareDecoding.value }
    }

    @Provides
    @Singleton
    fun jellyfin(@ApplicationContext context: Context): Jellyfin =
        KoiJellyfin.create(context, BuildConfig.VERSION_NAME)

    @Provides
    @Singleton
    fun embyClientInfo(@ApplicationContext context: Context): EmbyClientInfo =
        EmbyClientInfo.create(context, KoiJellyfin.CLIENT_NAME, BuildConfig.VERSION_NAME)
}
