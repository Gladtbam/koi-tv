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
import io.github.gladtbam.koi.core.data.update.AppUpdates
import io.github.gladtbam.koi.core.data.update.GitHubUpdates
import javax.inject.Singleton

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
    @Singleton
    fun playbackSettingsRepository(@ApplicationContext context: Context): PlaybackSettingsRepository =
        DataStorePlaybackSettingsRepository(
            DataStoreFactory.create(
                serializer = PlaybackSettingsSerializer,
                // 文件损坏时恢复默认设置
                corruptionHandler = ReplaceFileCorruptionHandler { PlaybackSettings() },
                produceFile = { context.dataStoreFile("playback_settings.json") },
            ),
        )

    @Provides
    fun playbackPrefetch(prefetch: DefaultPlaybackPrefetch): PlaybackPrefetch = prefetch

    @Provides
    @Singleton
    fun fontRulesRepository(@ApplicationContext context: Context): FontRulesRepository =
        DataStoreFontRulesRepository(
            DataStoreFactory.create(
                serializer = StoredFontRulesSerializer,
                // 文件损坏时当作没改过规则，不影响播放
                corruptionHandler = ReplaceFileCorruptionHandler { StoredFontRules() },
                produceFile = { context.dataStoreFile("font_rules.json") },
            ),
        )

    @Provides
    @Singleton
    fun homeLayoutRepository(@ApplicationContext context: Context): HomeLayoutRepository =
        DataStoreHomeLayoutRepository(
            DataStoreFactory.create(
                serializer = StoredHomeLayoutsSerializer,
                // 文件损坏时当作没改过，首页和导航用默认布局
                corruptionHandler = ReplaceFileCorruptionHandler { StoredHomeLayouts() },
                produceFile = { context.dataStoreFile("home_layout.json") },
            ),
        )

    @Provides
    @Singleton
    fun searchHistoryRepository(@ApplicationContext context: Context): SearchHistoryRepository =
        DataStoreSearchHistoryRepository(
            DataStoreFactory.create(
                serializer = StoredSearchHistorySerializer,
                corruptionHandler = ReplaceFileCorruptionHandler { StoredSearchHistory() },
                produceFile = { context.dataStoreFile("search_history.json") },
            ),
        )

    @Provides
    @Singleton
    fun playbackMemoryRepository(@ApplicationContext context: Context): PlaybackMemoryRepository =
        DataStorePlaybackMemoryRepository(
            DataStoreFactory.create(
                serializer = PlaybackMemorySerializer,
                // 文件损坏时当作什么都没记，不影响播放
                corruptionHandler = ReplaceFileCorruptionHandler { PlaybackMemory() },
                produceFile = { context.dataStoreFile("playback_memory.json") },
            ),
        )
}
