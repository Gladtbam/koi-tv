package io.github.gladtbam.koi.feature.settings.search

import io.github.gladtbam.koi.core.designsystem.theme.KoiThemeMode
import io.github.gladtbam.koi.feature.settings.R
import io.github.gladtbam.koi.feature.settings.SettingsCategory

internal fun interfaceEntries(): List<SettingEntry> = with(SettingsCategory.INTERFACE) {
    val follows: (SettingsShown) -> Boolean = { it.themeMode != KoiThemeMode.FIXED }
    val byTime: (SettingsShown) -> Boolean = { it.themeMode == KoiThemeMode.BY_TIME }
    listOf(
        row("language", R.string.settings_language),
        row("themeMode", R.string.settings_theme_mode),
        row("theme", R.string.settings_theme, null, { !follows(it) }, "themeMode"),
        row("lightTheme", R.string.settings_theme_light, null, follows, "themeMode"),
        row("darkTheme", R.string.settings_theme_dark, null, follows, "themeMode"),
        row("dayStart", R.string.settings_theme_day_start, null, byTime, "themeMode"),
        row("dayEnd", R.string.settings_theme_day_end, null, byTime, "themeMode"),
        row("uiScale", R.string.settings_ui_scale),
        row("screenMargins", R.string.settings_screen_margins, R.string.settings_screen_margins_detail),
        row("posterSize", R.string.settings_poster_size),
        row("titleDisplay", R.string.settings_title_display),
        row("posterRatings", R.string.settings_poster_ratings, R.string.settings_poster_ratings_detail),
        row("headerClock", R.string.settings_header_clock, R.string.settings_header_clock_detail),
        row("strongFocus", R.string.settings_strong_focus, R.string.settings_strong_focus_detail),
        row("keySounds", R.string.settings_key_sounds, R.string.settings_key_sounds_detail),
        row("simpleInterface", R.string.settings_simple_interface, R.string.settings_simple_interface_detail),
        row("animations", R.string.settings_animations, R.string.settings_animations_detail),
        row("backdrop", R.string.settings_backdrop, R.string.settings_backdrop_detail),
        row("posterColors", R.string.settings_poster_colors, R.string.settings_poster_colors_detail),
        row("missingEpisodes", R.string.settings_missing_episodes, R.string.settings_missing_episodes_detail),
        row(
            "homeLayout",
            R.string.settings_home_layout,
            R.string.settings_home_layout_detail,
            words = "启动 打开 进入 開啟 進入 start open launch 不再列出的剧 不再列出的影集 接下来 接下來 next up shows no longer listed",
        ),
        row("startOnBoot", R.string.settings_start_on_boot, R.string.settings_start_on_boot_detail),
        row("resumeOnOpen", R.string.settings_resume_on_open, R.string.settings_resume_on_open_detail),
        row("screensaver", R.string.settings_screensaver, R.string.settings_screensaver_detail),
    )
}
