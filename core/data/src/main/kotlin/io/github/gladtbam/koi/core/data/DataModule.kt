package io.github.gladtbam.koi.core.data

import android.content.Context
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.dataStoreFile
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.github.gladtbam.koi.core.data.certificates.PinnedCertificates
import io.github.gladtbam.koi.core.data.certificates.PreferencesPinStore
import io.github.gladtbam.koi.core.data.update.AppUpdates
import io.github.gladtbam.koi.core.data.update.GitHubUpdates
import io.github.gladtbam.koi.core.model.PlaybackService
import io.github.gladtbam.koi.core.model.ServerCertificates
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
    internal fun dataStoreSessionRepository(@ApplicationContext context: Context): DataStoreSessionRepository =
        DataStoreSessionRepository(
            DataStoreFactory.create(
                serializer = StoredSessionsSerializer,
                // 文件损坏时当作没有登录，不让应用启动崩溃
                corruptionHandler = ReplaceFileCorruptionHandler { StoredSessions() },
                produceFile = { context.dataStoreFile("sessions.json") },
            ),
        )

    @Provides
    internal fun sessionRepository(repository: DataStoreSessionRepository): SessionRepository = repository

    @Provides
    internal fun accountStore(repository: DataStoreSessionRepository): AccountStore = repository

    @Provides
    internal fun serverAddressStore(repository: DataStoreSessionRepository): ServerAddressStore = repository

    @Provides
    internal fun serverAddresses(addresses: DefaultServerAddresses): ServerAddresses = addresses

    @Provides
    internal fun accountGate(gate: DefaultAccountGate): AccountGate = gate

    @Provides
    fun recentBandwidth(estimator: BandwidthEstimator): RecentBandwidth = estimator

    @Provides
    internal fun signOut(signOut: DefaultSignOut): SignOut = signOut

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
            MemoryFallbackDataStore(
                DataStoreFactory.create(
                    serializer = PlaybackSettingsSerializer,
                    // 文件损坏时恢复默认设置
                    corruptionHandler = ReplaceFileCorruptionHandler { PlaybackSettings() },
                    produceFile = { context.dataStoreFile("playback_settings.json") },
                ),
            ),
        )

    @Provides
    internal fun uiScaleSetting(setting: PreferencesUiScaleSetting): UiScaleSetting = setting

    @Provides
    internal fun posterSizeSetting(setting: PreferencesPosterSizeSetting): PosterSizeSetting = setting

    @Provides
    fun playbackPrefetch(prefetch: DefaultPlaybackPrefetch): PlaybackPrefetch = prefetch

    @Provides
    @Singleton
    fun fontRulesRepository(@ApplicationContext context: Context): FontRulesRepository =
        DataStoreFontRulesRepository(
            MemoryFallbackDataStore(
                DataStoreFactory.create(
                    serializer = StoredFontRulesSerializer,
                    // 文件损坏时当作没改过规则，不影响播放
                    corruptionHandler = ReplaceFileCorruptionHandler { StoredFontRules() },
                    produceFile = { context.dataStoreFile("font_rules.json") },
                ),
            ),
        )

    @Provides
    @Singleton
    fun homeLayoutRepository(@ApplicationContext context: Context): HomeLayoutRepository =
        DataStoreHomeLayoutRepository(
            MemoryFallbackDataStore(
                DataStoreFactory.create(
                    serializer = StoredHomeLayoutsSerializer,
                    // 文件损坏时当作没改过，首页和导航用默认布局
                    corruptionHandler = ReplaceFileCorruptionHandler { StoredHomeLayouts() },
                    produceFile = { context.dataStoreFile("home_layout.json") },
                ),
            ),
        )

    @Provides
    @Singleton
    fun searchHistoryRepository(@ApplicationContext context: Context): SearchHistoryRepository =
        DataStoreSearchHistoryRepository(
            MemoryFallbackDataStore(
                DataStoreFactory.create(
                    serializer = StoredSearchHistorySerializer,
                    corruptionHandler = ReplaceFileCorruptionHandler { StoredSearchHistory() },
                    produceFile = { context.dataStoreFile("search_history.json") },
                ),
            ),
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
        MemoryFallbackDataStore(
            DataStoreFactory.create(
                serializer = StoredStopsSerializer,
                // 文件损坏时当作都报告过了
                corruptionHandler = ReplaceFileCorruptionHandler { StoredStops() },
                produceFile = { context.dataStoreFile("stopped_reports.json") },
            ),
        ),
        sessions,
        readySession,
        addresses,
        playbackService,
        playbackEvents,
    )

    @Provides
    fun connectionTest(
        sessions: SessionRepository,
        readySession: ReadySession,
        estimator: BandwidthEstimator,
    ): ConnectionTest = DefaultConnectionTest(sessions, readySession, estimator)

    @Provides
    @Singleton
    fun playbackMemoryRepository(@ApplicationContext context: Context): PlaybackMemoryRepository =
        DataStorePlaybackMemoryRepository(
            MemoryFallbackDataStore(
                DataStoreFactory.create(
                    serializer = PlaybackMemorySerializer,
                    // 文件损坏时当作什么都没记，不影响播放
                    corruptionHandler = ReplaceFileCorruptionHandler { PlaybackMemory() },
                    produceFile = { context.dataStoreFile("playback_memory.json") },
                ),
            ),
        )
}
