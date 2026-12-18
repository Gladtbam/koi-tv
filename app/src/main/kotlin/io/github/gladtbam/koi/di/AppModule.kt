package io.github.gladtbam.koi.di

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.github.gladtbam.koi.BuildConfig
import io.github.gladtbam.koi.player.engine.DeviceTier
import io.github.gladtbam.koi.player.engine.KoiPlayerFactory
import io.github.gladtbam.koi.server.emby.EmbyClientInfo
import io.github.gladtbam.koi.server.jellyfin.KoiJellyfin
import javax.inject.Singleton
import org.jellyfin.sdk.Jellyfin

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun deviceTier(@ApplicationContext context: Context): DeviceTier = DeviceTier.detect(context)

    @Provides
    fun playerFactory(@ApplicationContext context: Context, deviceTier: DeviceTier): KoiPlayerFactory =
        KoiPlayerFactory(context, deviceTier)

    @Provides
    @Singleton
    fun jellyfin(@ApplicationContext context: Context): Jellyfin =
        KoiJellyfin.create(context, BuildConfig.VERSION_NAME)

    @Provides
    @Singleton
    fun embyClientInfo(@ApplicationContext context: Context): EmbyClientInfo =
        EmbyClientInfo.create(context, KoiJellyfin.CLIENT_NAME, BuildConfig.VERSION_NAME)
}
