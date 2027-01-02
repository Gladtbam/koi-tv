package io.github.gladtbam.koi.feature.settings.search

import io.github.gladtbam.koi.core.designsystem.theme.KoiThemeMode
import io.github.gladtbam.koi.feature.settings.R
import io.github.gladtbam.koi.feature.settings.SettingsCategory

internal fun interfaceEntries(): List<SettingEntry> {
    val follows: (SettingsShown) -> Boolean = { it.themeMode != KoiThemeMode.FIXED }
    val byTime: (SettingsShown) -> Boolean = { it.themeMode == KoiThemeMode.BY_TIME }
    return listOf(
        SettingEntry(SettingsCategory.INTERFACE, "language", R.string.settings_language),
        SettingEntry(SettingsCategory.INTERFACE, "themeMode", R.string.settings_theme_mode),
        SettingEntry(SettingsCategory.INTERFACE, "theme", R.string.settings_theme, null, { !follows(it) }, "themeMode"),
        SettingEntry(
            SettingsCategory.INTERFACE,
            "lightTheme",
            R.string.settings_theme_light,
            null,
            follows,
            "themeMode",
        ),
        SettingEntry(SettingsCategory.INTERFACE, "darkTheme", R.string.settings_theme_dark, null, follows, "themeMode"),
        SettingEntry(
            SettingsCategory.INTERFACE,
            "dayStart",
            R.string.settings_theme_day_start,
            null,
            byTime,
            "themeMode",
        ),
        SettingEntry(SettingsCategory.INTERFACE, "dayEnd", R.string.settings_theme_day_end, null, byTime, "themeMode"),
        SettingEntry(SettingsCategory.INTERFACE, "uiScale", R.string.settings_ui_scale),
        SettingEntry(
            SettingsCategory.INTERFACE,
            "screenMargins",
            R.string.settings_screen_margins,
            R.string.settings_screen_margins_detail,
        ),
        SettingEntry(SettingsCategory.INTERFACE, "posterSize", R.string.settings_poster_size),
        SettingEntry(SettingsCategory.INTERFACE, "titleDisplay", R.string.settings_title_display),
        SettingEntry(
            SettingsCategory.INTERFACE,
            "posterRatings",
            R.string.settings_poster_ratings,
            R.string.settings_poster_ratings_detail,
        ),
        SettingEntry(
            SettingsCategory.INTERFACE,
            "headerClock",
            R.string.settings_header_clock,
            R.string.settings_header_clock_detail,
        ),
        SettingEntry(
            SettingsCategory.INTERFACE,
            "strongFocus",
            R.string.settings_strong_focus,
            R.string.settings_strong_focus_detail,
        ),
        SettingEntry(
            SettingsCategory.INTERFACE,
            "keySounds",
            R.string.settings_key_sounds,
            R.string.settings_key_sounds_detail,
        ),
        SettingEntry(
            SettingsCategory.INTERFACE,
            "simpleInterface",
            R.string.settings_simple_interface,
            R.string.settings_simple_interface_detail,
        ),
        SettingEntry(
            SettingsCategory.INTERFACE,
            "animations",
            R.string.settings_animations,
            R.string.settings_animations_detail,
        ),
        SettingEntry(
            SettingsCategory.INTERFACE,
            "backdrop",
            R.string.settings_backdrop,
            R.string.settings_backdrop_detail,
        ),
        SettingEntry(
            SettingsCategory.INTERFACE,
            "posterColors",
            R.string.settings_poster_colors,
            R.string.settings_poster_colors_detail,
        ),
        SettingEntry(
            SettingsCategory.INTERFACE,
            "missingEpisodes",
            R.string.settings_missing_episodes,
            R.string.settings_missing_episodes_detail,
        ),
        SettingEntry(
            SettingsCategory.INTERFACE,
            "homeLayout",
            R.string.settings_home_layout,
            R.string.settings_home_layout_detail,
            words = "启动 打开 进入 開啟 進入 start open launch 不再列出的剧 不再列出的影集 接下来 接下來 next up shows no longer listed",
        ),
        SettingEntry(
            SettingsCategory.INTERFACE,
            "startOnBoot",
            R.string.settings_start_on_boot,
            R.string.settings_start_on_boot_detail,
        ),
        SettingEntry(
            SettingsCategory.INTERFACE,
            "resumeOnOpen",
            R.string.settings_resume_on_open,
            R.string.settings_resume_on_open_detail,
        ),
        SettingEntry(
            SettingsCategory.INTERFACE,
            "screensaver",
            R.string.settings_screensaver,
            R.string.settings_screensaver_detail,
        ),
    )
}
