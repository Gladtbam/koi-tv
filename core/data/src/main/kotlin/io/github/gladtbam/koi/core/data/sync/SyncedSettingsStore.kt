package io.github.gladtbam.koi.core.data.sync

import io.github.gladtbam.koi.core.data.FontRulesRepository
import io.github.gladtbam.koi.core.data.HomeLayoutRepository
import io.github.gladtbam.koi.core.data.PlaybackSettingsRepository
import io.github.gladtbam.koi.core.data.PosterSizeSetting
import io.github.gladtbam.koi.core.data.TitleDisplaySetting
import io.github.gladtbam.koi.core.data.transfer.ThemeStore
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first

/** 会同步的设置分散在几个仓库里，这里合在一起读、一起换。 */
internal class SyncedSettingsStore @Inject constructor(
    private val playback: PlaybackSettingsRepository,
    private val homeLayouts: HomeLayoutRepository,
    private val fontRules: FontRulesRepository,
    private val theme: ThemeStore,
    private val posterSize: PosterSizeSetting,
    private val titleDisplay: TitleDisplaySetting,
) {
    fun isKnownTheme(theme: String): Boolean = this.theme.isKnown(theme)

    fun isKnownThemeMode(mode: String): Boolean = theme.isKnownMode(mode)

    fun settings(accountKey: String): Flow<SyncedSettings> = combine(
        playback.settings,
        homeLayouts.layout(accountKey),
        fontRules.rules,
        combine(theme.themes, theme.switchings, posterSize.size, titleDisplay.display) {
                theme,
                switching,
                posterSize,
                titleDisplay,
            ->
            SyncedSettings(
                theme = theme,
                themeSwitching = switching,
                posterSize = posterSize,
                titleDisplay = titleDisplay,
            )
        },
    ) { playback, home, fonts, appearance ->
        appearance.copy(playback = playback, home = home, fonts = fonts)
    }

    suspend fun current(accountKey: String): SyncedSettings = settings(accountKey).first()

    /**
     * 把 [current] 换成 [updated]，一样的不写。写的时候可能正好又改了，[settle] 按那时的设置重新算一次。
     */
    suspend fun update(
        accountKey: String,
        current: SyncedSettings,
        updated: SyncedSettings,
        settle: (SyncedSettings) -> SyncedSettings = { updated },
    ) {
        if (updated.playback != current.playback) playback.update { settle(current.copy(playback = it)).playback }
        if (updated.home != current.home) homeLayouts.update(accountKey) { settle(current.copy(home = it)).home }
        if (updated.fonts != current.fonts) {
            fontRules.replace(settle(current.copy(fonts = fontRules.rules.first())).fonts)
        }
        if (updated.theme != current.theme) theme.set(settle(current.copy(theme = theme.current())).theme)
        if (updated.themeSwitching != current.themeSwitching) {
            theme.setSwitching(settle(current.copy(themeSwitching = theme.currentSwitching())).themeSwitching)
        }
        if (updated.posterSize != current.posterSize) {
            posterSize.set(settle(current.copy(posterSize = posterSize.size.value)).posterSize)
        }
        if (updated.titleDisplay != current.titleDisplay) {
            titleDisplay.set(settle(current.copy(titleDisplay = titleDisplay.display.value)).titleDisplay)
        }
    }
}
