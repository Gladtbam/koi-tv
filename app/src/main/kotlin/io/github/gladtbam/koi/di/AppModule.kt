package io.github.gladtbam.koi.di

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.github.gladtbam.koi.BuildConfig
import io.github.gladtbam.koi.core.data.ApplicationScope
import io.github.gladtbam.koi.core.data.EncryptedDns
import io.github.gladtbam.koi.core.data.PlaybackSettingsRepository
import io.github.gladtbam.koi.core.data.VersionSupportCheck
import io.github.gladtbam.koi.core.data.update.UpdateTarget
import io.github.gladtbam.koi.core.model.Connections
import io.github.gladtbam.koi.core.model.DeviceName
import io.github.gladtbam.koi.core.model.DnsCheck
import io.github.gladtbam.koi.core.model.ServerRoutes
import io.github.gladtbam.koi.core.model.ServerTls
import io.github.gladtbam.koi.core.model.WakeOnLan
import io.github.gladtbam.koi.core.ui.ApkVariant
import io.github.gladtbam.koi.core.ui.readAppVersion
import io.github.gladtbam.koi.player.engine.DeviceTier
import io.github.gladtbam.koi.player.engine.KoiPlayerFactory
import io.github.gladtbam.koi.server.common.DnsOverHttpsCheck
import io.github.gladtbam.koi.server.common.KoiConnections
import io.github.gladtbam.koi.server.common.NetworkReturns
import io.github.gladtbam.koi.server.common.SystemNetworkReturns
import io.github.gladtbam.koi.server.common.UdpWakeOnLan
import io.github.gladtbam.koi.server.emby.EmbyClientInfo
import io.github.gladtbam.koi.server.jellyfin.KoiJellyfin
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext
import org.jellyfin.sdk.Jellyfin

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun deviceTier(@ApplicationContext context: Context): DeviceTier = DeviceTier.detect(context)

    @Provides
    fun wakeOnLan(): WakeOnLan = UdpWakeOnLan()

    @Provides
    fun networkReturns(@ApplicationContext context: Context): NetworkReturns = SystemNetworkReturns(context)

    @Provides
    @Singleton
    fun connections(tls: ServerTls, dns: EncryptedDns): Connections = KoiConnections(tls) { dns.address.value }

    @Provides
    fun dnsCheck(): DnsCheck = DnsOverHttpsCheck

    @Provides
    @Singleton
    fun playerFactory(
        @ApplicationContext context: Context,
        deviceTier: DeviceTier,
        playbackSettings: PlaybackSettingsRepository,
        routes: ServerRoutes,
        @ApplicationScope scope: CoroutineScope,
    ): KoiPlayerFactory {
        // 判断能不能直接播放时同步读，所以先读进内存
        val slowSoftwareDecoding = playbackSettings.settings
            .map { it.slowSoftwareDecoding }
            .stateIn(scope, SharingStarted.Eagerly, emptySet())
        return KoiPlayerFactory(context, deviceTier, routes) { slowSoftwareDecoding.value }
    }

    /** 第一次要查询设备的解码器，几十到上百毫秒，放在后台线程。 */
    @Provides
    fun versionSupportCheck(playerFactory: KoiPlayerFactory): VersionSupportCheck =
        VersionSupportCheck { version, audioIndex, conditions ->
            withContext(Dispatchers.Default) {
                playerFactory.device.versionSupport(
                    version,
                    audioIndex,
                    conditions.quality,
                    conditions.hdrVideo,
                    conditions.decoding,
                    conditions.serverTranscodes,
                )
            }
        }

    @Provides
    @Singleton
    fun jellyfin(
        @ApplicationContext context: Context,
        tls: ServerTls,
        routes: ServerRoutes,
        deviceName: DeviceName,
    ): Jellyfin = KoiJellyfin.create(context, BuildConfig.VERSION_NAME, tls, routes, deviceName)

    @Provides
    @Singleton
    fun embyClientInfo(@ApplicationContext context: Context, deviceName: DeviceName): EmbyClientInfo =
        EmbyClientInfo.create(context, KoiJellyfin.CLIENT_NAME, BuildConfig.VERSION_NAME, deviceName)

    /** 检查更新用的这个安装包的信息：版本、CI 构建的提交号，以及按位数和版本选安装包用的文件名后缀。 */
    @Provides
    @Singleton
    fun updateTarget(@ApplicationContext context: Context): UpdateTarget {
        val version = readAppVersion(context)
        val abi = when (version.variant) {
            ApkVariant.ARM64 -> "arm64-v8a"
            ApkVariant.ARM32 -> "armeabi-v7a"
            ApkVariant.UNIVERSAL, null -> "universal"
        }
        val edition = if (BuildConfig.TELEMETRY_BUILD) "" else "-no-telemetry"
        return UpdateTarget(
            apiBase = BuildConfig.UPDATE_API.ifEmpty { null },
            versionName = BuildConfig.VERSION_NAME,
            commit = version.commit,
            assetSuffix = "$edition-$abi.apk",
        )
    }
}
