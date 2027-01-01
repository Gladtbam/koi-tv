package io.github.gladtbam.koi.feature.settings.search

import androidx.annotation.StringRes
import io.github.gladtbam.koi.core.data.LanguagePreference
import io.github.gladtbam.koi.core.data.PlaybackSettings
import io.github.gladtbam.koi.core.designsystem.theme.KoiThemeMode
import io.github.gladtbam.koi.core.ui.R as UiR
import io.github.gladtbam.koi.feature.settings.R
import io.github.gladtbam.koi.feature.settings.SettingsCategory
import io.github.gladtbam.koi.feature.settings.SettingsDestination
import io.github.gladtbam.koi.feature.settings.category.ABOUT_LINKS

/** 搜得到的一项设置：在哪个分类的哪一行。 */
internal class SettingEntry(
    val category: SettingsCategory,
    /** 那一行的焦点 key，见 `settingRow`。 */
    val row: String,
    @param:StringRes val title: Int,
    /** 也用来找，比如搜“功放”找到“音频直通”。带参数的说明、写着现在是什么状态的说明不放进来。 */
    @param:StringRes val detail: Int? = null,
    /** 那一行现在有没有。 */
    val shown: (SettingsShown) -> Boolean = { true },
    /** 那一行现在没有时改到这一行：由它决定那一行有没有。没有这样的一行时搜不到。 */
    val controlledBy: String? = null,
    /** 改了 [controlledBy] 那一行，这一行会不会有。不会有时搜不到。 */
    val possible: (SettingsShown) -> Boolean = { true },
    /** 标题和说明里没有、但也该找得到的词。 */
    val words: String? = null,
)

/** 有些设置只在一定情况下才有，这里是用来判断的。 */
internal data class SettingsShown(
    val playback: PlaybackSettings = PlaybackSettings(),
    val themeMode: KoiThemeMode = KoiThemeMode.FIXED,
    val severalAccounts: Boolean = false,
    val administrator: Boolean = false,
    val quickConnect: Boolean = false,
    val localNetworkBlocked: Boolean = false,
    val bufferSizes: Boolean = false,
    /** 插着能放缓冲的 U 盘，或者以前选过。 */
    val bufferPlaces: Boolean = false,
    val updates: Boolean = false,
    val errorReports: Boolean = false,
)

/** 全部能搜的设置，按页面上的顺序。加了设置要在这里也加上，漏了 `SettingEntriesTest` 会报错。 */
internal val SETTING_ENTRIES: List<SettingEntry> =
    accountEntries() + interfaceEntries() + playbackEntries() + audioEntries() +
        subtitleEntries() + remoteEntries() + aboutEntries()

private fun accountEntries() = listOf(
    SettingEntry(SettingsCategory.ACCOUNTS, "add", R.string.settings_add_account),
    SettingEntry(SettingsCategory.ACCOUNTS, "signOut", R.string.settings_sign_out),
    SettingEntry(SettingsCategory.ACCOUNTS, "pin", R.string.settings_pin),
    SettingEntry(SettingsCategory.ACCOUNTS, "settingsLock", R.string.settings_lock, R.string.settings_lock_detail),
    SettingEntry(
        SettingsCategory.ACCOUNTS,
        "askOnStart",
        R.string.settings_ask_account,
        R.string.settings_ask_account_detail,
        { it.severalAccounts },
    ),
    SettingEntry(
        SettingsCategory.ACCOUNTS,
        "accountNames",
        R.string.account_names_title,
        R.string.account_names_detail,
    ),
    SettingEntry(
        SettingsCategory.ACCOUNTS,
        "localNetwork",
        R.string.settings_local_network,
        R.string.settings_local_network_detail,
        { it.localNetworkBlocked },
    ),
    SettingEntry(SettingsCategory.ACCOUNTS, "serverAddresses", R.string.server_addresses_title),
    SettingEntry(SettingsCategory.ACCOUNTS, "serverWake", R.string.server_wake_title),
    SettingEntry(
        SettingsCategory.ACCOUNTS,
        "customHeaders",
        UiR.string.ui_headers_title,
        R.string.settings_headers_detail,
    ),
    SettingEntry(SettingsCategory.ACCOUNTS, "serverProxy", UiR.string.ui_proxy_title),
    SettingEntry(
        SettingsCategory.ACCOUNTS,
        "encryptedDns",
        R.string.settings_dns,
        R.string.settings_dns_detail,
        words = "DoH DNS over HTTPS",
    ),
    SettingEntry(SettingsCategory.ACCOUNTS, "connection", R.string.settings_connection),
    SettingEntry(SettingsCategory.ACCOUNTS, "parallelLoading", R.string.settings_parallel_loading),
    SettingEntry(SettingsCategory.ACCOUNTS, "settingsSync", R.string.settings_sync),
    SettingEntry(SettingsCategory.ACCOUNTS, "libraryScan", R.string.settings_scan, null, { it.administrator }),
    SettingEntry(SettingsCategory.ACCOUNTS, "quickConnect", R.string.settings_quick_connect, null, { it.quickConnect }),
)

private fun interfaceEntries(): List<SettingEntry> {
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
        SettingEntry(SettingsCategory.INTERFACE, "posterSize", R.string.settings_poster_size),
        SettingEntry(SettingsCategory.INTERFACE, "titleDisplay", R.string.settings_title_display),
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
            words = "启动 打开 进入 開啟 進入 start open launch 不再列出 接下来 接下來 next up",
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

private fun playbackEntries(): List<SettingEntry> {
    val atNight: (SettingsShown) -> Boolean = { it.playback.nightSchedule.enabled }
    return listOf(
        SettingEntry(
            SettingsCategory.PLAYBACK,
            "autoFrameRate",
            R.string.settings_auto_frame_rate,
            R.string.settings_auto_frame_rate_detail,
        ),
        SettingEntry(
            SettingsCategory.PLAYBACK,
            "matchResolution",
            R.string.settings_match_resolution,
            R.string.settings_match_resolution_detail,
        ),
        SettingEntry(
            SettingsCategory.PLAYBACK,
            "autoPlayNext",
            R.string.settings_auto_play_next,
            R.string.settings_auto_play_next_detail,
        ),
        SettingEntry(
            SettingsCategory.PLAYBACK,
            "skipSpecials",
            R.string.settings_skip_specials,
            R.string.settings_skip_specials_detail,
        ),
        SettingEntry(
            SettingsCategory.PLAYBACK,
            "autoPlayCollection",
            R.string.settings_auto_play_collection,
            R.string.settings_auto_play_collection_detail,
        ),
        SettingEntry(
            SettingsCategory.PLAYBACK,
            "suggestAfterPlay",
            R.string.settings_suggest_after_play,
            R.string.settings_suggest_after_play_detail,
        ),
        SettingEntry(SettingsCategory.PLAYBACK, "skipIntro", R.string.settings_skip_intro),
        SettingEntry(
            SettingsCategory.PLAYBACK,
            "firstIntro",
            R.string.settings_first_intro,
            R.string.settings_first_intro_detail,
        ),
        SettingEntry(
            SettingsCategory.PLAYBACK,
            "skipOutro",
            R.string.settings_skip_outro,
            R.string.settings_skip_outro_detail,
        ),
        SettingEntry(SettingsCategory.PLAYBACK, "skipPreview", R.string.settings_skip_preview),
        SettingEntry(
            SettingsCategory.PLAYBACK,
            "recognizeOpenings",
            R.string.settings_recognize_openings,
            R.string.settings_recognize_openings_detail,
        ),
        SettingEntry(
            SettingsCategory.PLAYBACK,
            "resumeRewind",
            R.string.settings_resume_rewind,
            R.string.settings_resume_rewind_description,
        ),
        SettingEntry(
            SettingsCategory.PLAYBACK,
            "pauseInfo",
            R.string.settings_pause_info,
            R.string.settings_pause_info_detail,
        ),
        SettingEntry(SettingsCategory.PLAYBACK, "playingClock", R.string.settings_playing_clock),
        SettingEntry(
            SettingsCategory.PLAYBACK,
            "nightSchedule",
            R.string.settings_night_schedule,
            R.string.settings_night_schedule_detail,
        ),
        SettingEntry(
            SettingsCategory.PLAYBACK,
            "nightStart",
            R.string.settings_night_start,
            null,
            atNight,
            "nightSchedule",
        ),
        SettingEntry(
            SettingsCategory.PLAYBACK,
            "nightEnd",
            R.string.settings_night_end,
            null,
            atNight,
            "nightSchedule",
        ),
        SettingEntry(
            SettingsCategory.PLAYBACK,
            "nightBrightness",
            R.string.settings_night_brightness,
            null,
            atNight,
            "nightSchedule",
        ),
        SettingEntry(
            SettingsCategory.PLAYBACK,
            "nightSound",
            R.string.settings_night_sound,
            R.string.settings_night_sound_detail,
            atNight,
            "nightSchedule",
        ),
        SettingEntry(
            SettingsCategory.PLAYBACK,
            "defaultQuality",
            R.string.settings_default_quality,
            R.string.settings_default_quality_detail,
        ),
        SettingEntry(
            SettingsCategory.PLAYBACK,
            "awayQuality",
            R.string.settings_away_quality,
            R.string.settings_away_quality_detail,
        ),
        SettingEntry(
            SettingsCategory.PLAYBACK,
            "lowerQualityOnSlowNetwork",
            R.string.settings_lower_quality_on_slow_network,
            R.string.settings_lower_quality_on_slow_network_detail,
        ),
        SettingEntry(
            SettingsCategory.PLAYBACK,
            "bufferSize",
            R.string.settings_buffer_size,
            R.string.settings_buffer_size_detail,
            { it.bufferSizes },
        ),
        SettingEntry(SettingsCategory.PLAYBACK, "bufferToStorage", R.string.settings_buffer_to_storage),
        SettingEntry(
            SettingsCategory.PLAYBACK,
            "bufferVolume",
            R.string.settings_buffer_place,
            R.string.settings_buffer_place_detail,
            shown = { it.playback.bufferToStorage && it.bufferPlaces },
            controlledBy = "bufferToStorage",
            possible = { it.bufferPlaces },
        ),
        SettingEntry(
            SettingsCategory.PLAYBACK,
            "hdrVideo",
            R.string.settings_hdr_video,
            R.string.settings_hdr_video_detail,
        ),
        SettingEntry(
            SettingsCategory.PLAYBACK,
            "castReceiver",
            R.string.settings_cast_receiver,
            R.string.settings_cast_receiver_detail,
        ),
        SettingEntry(SettingsCategory.PLAYBACK, "decodeRecords", R.string.settings_decode_records),
    )
}

private fun audioEntries() = listOf(
    SettingEntry(
        SettingsCategory.AUDIO,
        "audioLanguage",
        R.string.settings_audio_language,
        R.string.settings_audio_language_detail,
    ),
    SettingEntry(
        SettingsCategory.AUDIO,
        "passthrough",
        R.string.settings_passthrough,
        R.string.settings_passthrough_description,
        words = "AC-3 E-AC-3 DTS-HD TrueHD",
    ),
    SettingEntry(
        SettingsCategory.AUDIO,
        "dolbyDigitalOutput",
        R.string.settings_dolby_digital,
        R.string.settings_dolby_digital_detail,
    ),
    SettingEntry(
        SettingsCategory.AUDIO,
        "pcmChannels",
        R.string.settings_pcm_channels,
        R.string.settings_pcm_channels_detail,
    ),
    SettingEntry(
        SettingsCategory.AUDIO,
        "fullDepthAudio",
        R.string.settings_full_depth_audio,
        R.string.settings_full_depth_audio_detail,
        words = "24-bit FLAC TrueHD",
    ),
    SettingEntry(
        SettingsCategory.AUDIO,
        "leadingSilence",
        R.string.settings_leading_silence,
        R.string.settings_leading_silence_detail,
    ),
    SettingEntry(
        SettingsCategory.AUDIO,
        "dialogueBoost",
        R.string.settings_dialogue_boost,
        R.string.settings_dialogue_boost_detail,
    ),
    SettingEntry(
        SettingsCategory.AUDIO,
        "volumeLeveling",
        R.string.settings_volume_leveling,
        R.string.settings_volume_leveling_detail,
    ),
    SettingEntry(
        SettingsCategory.AUDIO,
        "nightMode",
        R.string.settings_night_mode,
        R.string.settings_night_mode_detail,
    ),
    SettingEntry(
        SettingsCategory.AUDIO,
        "soundTest",
        R.string.settings_sound_test,
        R.string.settings_sound_test_detail,
    ),
)

private fun subtitleEntries(): List<SettingEntry> {
    val shows: (SettingsShown) -> Boolean = { it.playback.languages.subtitle != LanguagePreference.SUBTITLES_OFF }
    return listOf(
        SettingEntry(
            SettingsCategory.SUBTITLES,
            "subtitleLanguage",
            R.string.settings_subtitle_language,
            R.string.settings_subtitle_language_detail,
        ),
        SettingEntry(
            SettingsCategory.SUBTITLES,
            "hideOtherSubtitles",
            R.string.settings_hide_other_subtitles,
            R.string.settings_hide_other_subtitles_detail,
            { it.playback.languages.subtitle != null && shows(it) },
            "subtitleLanguage",
        ),
        SettingEntry(
            SettingsCategory.SUBTITLES,
            "understoodLanguages",
            R.string.settings_understood_languages,
            R.string.settings_understood_languages_detail,
            shows,
            "subtitleLanguage",
        ),
        SettingEntry(
            SettingsCategory.SUBTITLES,
            "subtitleKeywords",
            R.string.settings_subtitle_keywords,
            R.string.settings_subtitle_keywords_detail,
            shows,
            "subtitleLanguage",
        ),
        SettingEntry(
            SettingsCategory.SUBTITLES,
            "subtitlesInBlackBar",
            R.string.settings_subtitles_in_black_bar,
            R.string.settings_subtitles_in_black_bar_detail,
        ),
        SettingEntry(
            SettingsCategory.SUBTITLES,
            "alignSubtitles",
            R.string.settings_align_subtitles,
            R.string.settings_align_subtitles_detail,
        ),
        SettingEntry(
            SettingsCategory.SUBTITLES,
            "secondarySubtitlePosition",
            R.string.settings_secondary_subtitle_position,
            R.string.settings_secondary_subtitle_position_detail,
        ),
        SettingEntry(
            SettingsCategory.SUBTITLES,
            "subtitleResolution",
            R.string.settings_subtitle_resolution,
            R.string.settings_subtitle_resolution_detail,
        ),
        SettingEntry(SettingsCategory.SUBTITLES, "textSubtitleStyle", R.string.settings_text_subtitle_style),
        SettingEntry(SettingsCategory.SUBTITLES, "fonts", R.string.settings_fonts, R.string.settings_fonts_detail),
    )
}

private fun remoteEntries() = listOf(
    SettingEntry(
        SettingsCategory.REMOTE,
        "remoteKeys",
        R.string.settings_remote_keys,
        R.string.settings_remote_keys_detail,
    ),
    SettingEntry(SettingsCategory.REMOTE, "keyHelp", R.string.settings_key_help, R.string.settings_key_help_detail),
    SettingEntry(
        SettingsCategory.REMOTE,
        "seekBack",
        R.string.settings_seek_back,
        R.string.settings_seek_back_description,
    ),
    SettingEntry(
        SettingsCategory.REMOTE,
        "seekForward",
        R.string.settings_seek_forward,
        R.string.settings_seek_forward_description,
    ),
    SettingEntry(
        SettingsCategory.REMOTE,
        "seekStep",
        R.string.settings_seek_step,
        R.string.settings_seek_step_description,
    ),
)

private fun aboutEntries() = listOf(
    SettingEntry(SettingsCategory.ABOUT, "updateCheck", R.string.settings_update_check),
    SettingEntry(
        SettingsCategory.ABOUT,
        "updateAuto",
        R.string.settings_update_auto,
        R.string.settings_update_auto_detail,
        { it.updates },
    ),
    SettingEntry(
        SettingsCategory.ABOUT,
        "updateTest",
        R.string.settings_update_test_channel,
        R.string.settings_update_test_channel_detail,
        { it.updates },
    ),
    SettingEntry(
        SettingsCategory.ABOUT,
        SettingsDestination.DOWNLOAD_MIRROR.name,
        R.string.settings_mirror,
        R.string.settings_mirror_detail,
    ),
    SettingEntry(
        SettingsCategory.ABOUT,
        "errorReports",
        R.string.settings_error_reports,
        R.string.settings_error_reports_detail,
        { it.errorReports },
    ),
    SettingEntry(SettingsCategory.ABOUT, "resetSettings", R.string.settings_reset, R.string.settings_reset_detail),
    SettingEntry(SettingsCategory.ABOUT, "guide", R.string.settings_guide, R.string.settings_guide_detail),
) + ABOUT_LINKS.map { SettingEntry(SettingsCategory.ABOUT, it.destination.name, it.title, it.detail) }
