package io.github.gladtbam.koi.core.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.Serializer
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.dataStoreFile
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.github.gladtbam.koi.core.data.certificates.PinnedCertificates
import io.github.gladtbam.koi.core.data.certificates.PreferencesPinStore
import io.github.gladtbam.koi.core.data.dlna.CastReceiver
import io.github.gladtbam.koi.core.data.network.DefaultLocalNetworkAccess
import io.github.gladtbam.koi.core.data.network.LocalNetworkAccess
import io.github.gladtbam.koi.core.data.remote.RemoteControl
import io.github.gladtbam.koi.core.data.sync.DefaultSettingsSync
import io.github.gladtbam.koi.core.data.sync.SettingsSync
import io.github.gladtbam.koi.core.data.sync.StoredSyncSerializer
import io.github.gladtbam.koi.core.data.sync.SyncedSettingsStore
import io.github.gladtbam.koi.core.data.update.AppUpdates
import io.github.gladtbam.koi.core.data.update.GitHubUpdates
import io.github.gladtbam.koi.core.model.ClientSettingsService
import io.github.gladtbam.koi.core.model.DeviceName
import io.github.gladtbam.koi.core.model.PlaybackService
import io.github.gladtbam.koi.core.model.ServerAuthenticator
import io.github.gladtbam.koi.core.model.ServerCertificates
import io.github.gladtbam.koi.core.model.ServerRoutes
import io.github.gladtbam.koi.core.model.ServerTls
import javax.inject.Singleton
import javax.net.ssl.HttpsURLConnection

@Module
@InstallIn(SingletonComponent::class)
internal object DataModule {

    @Provides
    fun appUpdates(updates: GitHubUpdates): AppUpdates = updates

    @Provides
    @Singleton
    internal fun sessionFile(@ApplicationContext context: Context, routes: ServerRouteTable): SessionFile =
        SessionFile(context.jsonStore("sessions.json", StoredSessionsSerializer), routes)

    @Provides
    @Singleton
    internal fun sessionRepository(file: SessionFile): SessionRepository = DataStoreSessionRepository(file)

    @Provides
    @Singleton
    internal fun accountStore(file: SessionFile): AccountStore = DataStoreAccountStore(file)

    @Provides
    @Singleton
    internal fun settingsPinStore(file: SessionFile): SettingsPinStore = DataStoreSettingsPinStore(file)

    @Provides
    internal fun settingsLock(lock: DefaultSettingsLock): SettingsLock = lock

    @Provides
    @Singleton
    internal fun serverAddressStore(file: SessionFile): ServerAddressStore = DataStoreServerAddressStore(file)

    @Provides
    @Singleton
    internal fun routeSettings(file: SessionFile): DataStoreRouteSettings = DataStoreRouteSettings(file)

    @Provides
    internal fun customHeaders(settings: DataStoreRouteSettings): CustomHeaders = settings

    @Provides
    internal fun serverRoutes(table: ServerRouteTable): ServerRoutes = table

    @Provides
    internal fun encryptedDns(dns: PreferencesEncryptedDns): EncryptedDns = dns

    @Provides
    internal fun loginHeaders(table: ServerRouteTable): LoginHeaders = table

    @Provides
    internal fun loginProxy(table: ServerRouteTable): LoginProxy = table

    @Provides
    internal fun serverProxies(settings: DataStoreRouteSettings): ServerProxies = settings

    @Provides
    internal fun serverAddresses(addresses: DefaultServerAddresses): ServerAddresses = addresses

    @Provides
    internal fun lanAddresses(addresses: DefaultLanAddresses): LanAddresses = addresses

    @Provides
    @Singleton
    internal fun addressSpeeds(
        sessions: SessionRepository,
        store: ServerAddressStore,
        addresses: ServerAddresses,
        authenticator: ServerAuthenticator,
        readySession: ReadySession,
        remoteControl: RemoteControl,
        castReceiver: CastReceiver,
        estimator: BandwidthEstimator,
    ): AddressSpeeds = DefaultAddressSpeeds(
        sessions,
        store,
        addresses,
        authenticator,
        readySession.whileVisible,
        isPlaying = anyPlayback(remoteControl, castReceiver),
        now = System::currentTimeMillis,
        measure = { session ->
            estimator.latencyMillis(session)?.let { latency ->
                estimator.remeasure(session)?.let { AddressSpeed.Measured(latency, it.total) }
            }
        },
    )

    @Provides
    internal fun localNetworkAccess(access: DefaultLocalNetworkAccess): LocalNetworkAccess = access

    @Provides
    internal fun accountGate(gate: DefaultAccountGate): AccountGate = gate

    @Provides
    fun recentBandwidth(estimator: BandwidthEstimator): RecentBandwidth = estimator

    @Provides
    fun parallelLoading(store: ServerAddressStore): ParallelLoadingSetting =
        ParallelLoadingSetting { server, enabled -> store.setParallelLoading(server.id, enabled) }

    @Provides
    internal fun signOut(signOut: DefaultSignOut): SignOut = signOut

    @Provides
    @Singleton
    internal fun seriesSounds(sounds: FileSeriesSoundsRepository): SeriesSoundsRepository = sounds

    @Provides
    internal fun otherAccounts(accounts: DefaultOtherAccounts): OtherAccounts = accounts

    @Provides
    @Singleton
    internal fun pinnedCertificates(@ApplicationContext context: Context): PinnedCertificates = PinnedCertificates(
        system = PinnedCertificates.systemTrustManager(),
        // 应用启动后会换成我们自己的，这里在那之前取系统的
        systemHostnames = HttpsURLConnection.getDefaultHostnameVerifier(),
        pins = PreferencesPinStore(context),
    )

    @Provides
    internal fun serverTls(certificates: PinnedCertificates): ServerTls = certificates

    @Provides
    internal fun serverCertificates(certificates: PinnedCertificates): ServerCertificates = certificates

    @Provides
    @Singleton
    fun playbackSettingsRepository(@ApplicationContext context: Context): PlaybackSettingsRepository =
        DataStorePlaybackSettingsRepository(
            MemoryFallbackDataStore(context.jsonStore("playback_settings.json", PlaybackSettingsSerializer)),
        )

    @Provides
    internal fun uiScaleSetting(setting: PreferencesUiScaleSetting): UiScaleSetting = setting

    @Provides
    internal fun posterSizeSetting(setting: PreferencesPosterSizeSetting): PosterSizeSetting = setting

    @Provides
    internal fun deviceNameSetting(setting: PreferencesDeviceName): DeviceNameSetting = setting

    @Provides
    fun deviceName(setting: DeviceNameSetting): DeviceName = setting

    @Provides
    internal fun titleDisplaySetting(setting: PreferencesTitleDisplaySetting): TitleDisplaySetting = setting

    @Provides
    fun playbackPrefetch(prefetch: DefaultPlaybackPrefetch): PlaybackPrefetch = prefetch

    @Provides
    @Singleton
    fun fontRulesRepository(@ApplicationContext context: Context): FontRulesRepository = DataStoreFontRulesRepository(
        MemoryFallbackDataStore(context.jsonStore("font_rules.json", StoredFontRulesSerializer)),
    )

    @Provides
    @Singleton
    fun homeLayoutRepository(@ApplicationContext context: Context): HomeLayoutRepository =
        DataStoreHomeLayoutRepository(
            MemoryFallbackDataStore(context.jsonStore("home_layout.json", StoredHomeLayoutsSerializer)),
        )

    @Provides
    @Singleton
    fun libraryViewRepository(@ApplicationContext context: Context): LibraryViewRepository =
        DataStoreLibraryViewRepository(
            MemoryFallbackDataStore(context.jsonStore("library_views.json", StoredLibraryViewsSerializer)),
        )

    @Provides
    @Singleton
    fun rewatchRepository(@ApplicationContext context: Context): RewatchRepository = DataStoreRewatchRepository(
        MemoryFallbackDataStore(context.jsonStore("rewatches.json", StoredRewatchesSerializer)),
    )

    @Provides
    @Singleton
    fun droppedSeriesRepository(@ApplicationContext context: Context): DroppedSeriesRepository =
        DataStoreDroppedSeriesRepository(
            MemoryFallbackDataStore(context.jsonStore("dropped_series.json", StoredDroppedSeriesSerializer)),
        )

    @Provides
    @Singleton
    fun libraryVisitRepository(@ApplicationContext context: Context): LibraryVisitRepository =
        DataStoreLibraryVisitRepository(
            MemoryFallbackDataStore(context.jsonStore("library_visits.json", StoredLibraryVisitsSerializer)),
        )

    @Provides
    @Singleton
    fun searchHistoryRepository(@ApplicationContext context: Context): SearchHistoryRepository =
        DataStoreSearchHistoryRepository(
            MemoryFallbackDataStore(context.jsonStore("search_history.json", StoredSearchHistorySerializer)),
        )

    @Provides
    @Singleton
    fun stoppedReports(
        @ApplicationContext context: Context,
        sessions: SessionRepository,
        readySession: ReadySession,
        addresses: ServerAddresses,
        playbackService: PlaybackService,
        playbackEvents: PlaybackEvents,
    ): StoppedReports = DefaultStoppedReports(
        MemoryFallbackDataStore(context.jsonStore("stopped_reports.json", StoredStopsSerializer)),
        sessions,
        readySession,
        addresses,
        playbackService,
        playbackEvents,
    )

    @Provides
    @Singleton
    internal fun settingsSync(
        @ApplicationContext context: Context,
        settings: SyncedSettingsStore,
        service: ClientSettingsService,
        readySession: ReadySession,
        remoteControl: RemoteControl,
        castReceiver: CastReceiver,
    ): SettingsSync = DefaultSettingsSync(
        MemoryFallbackDataStore(context.jsonStore("settings_sync.json", StoredSyncSerializer)),
        settings,
        service,
        readySession,
        isPlaying = anyPlayback(remoteControl, castReceiver),
    )

    @Provides
    fun connectionTest(
        sessions: SessionRepository,
        readySession: ReadySession,
        estimator: BandwidthEstimator,
    ): ConnectionTest = DefaultConnectionTest(sessions, readySession, estimator)

    @Provides
    @Singleton
    fun playbackMemoryStore(@ApplicationContext context: Context): DataStore<PlaybackMemory> =
        MemoryFallbackDataStore(context.jsonStore("playback_memory.json", PlaybackMemorySerializer))

    @Provides
    @Singleton
    fun playbackMemoryRepository(store: DataStore<PlaybackMemory>): PlaybackMemoryRepository =
        DataStorePlaybackMemoryRepository(store)

    @Provides
    fun rememberedChoices(store: DataStore<PlaybackMemory>): RememberedChoices = DataStoreRememberedChoices(store)
}

/**
 * 存在应用私有目录里的 JSON 文件 [name]，以后不能改名，改了就读不到以前存的。
 * 文件损坏时当作还没存过，不让应用启动崩溃，也不影响播放。
 */
private fun <T> Context.jsonStore(name: String, serializer: Serializer<T>): DataStore<T> = DataStoreFactory.create(
    serializer = serializer,
    corruptionHandler = ReplaceFileCorruptionHandler { serializer.defaultValue },
    produceFile = { dataStoreFile(name) },
)
