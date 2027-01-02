package io.github.gladtbam.koi.feature.settings.search

import androidx.annotation.StringRes
import io.github.gladtbam.koi.core.data.LanguagePreference
import io.github.gladtbam.koi.core.data.PlaybackSettings
import io.github.gladtbam.koi.core.designsystem.theme.KoiThemeMode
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
    @param:StringRes val detail: Int?,
    /** 那一行现在有没有。 */
    val shown: (SettingsShown) -> Boolean,
    /** 那一行现在没有时改到这一行：由它决定那一行有没有。没有这样的一行时搜不到。 */
    val controlledBy: String?,
    /** 改了 [controlledBy] 那一行，这一行会不会有。不会有时搜不到。 */
    val possible: (SettingsShown) -> Boolean,
    /** 标题和说明里没有、但也该找得到的词。 */
    val words: String?,
)

/** 这个分类里的一行，参数见 [SettingEntry]。 */
internal fun SettingsCategory.row(
    row: String,
    @StringRes title: Int,
    @StringRes detail: Int? = null,
    shown: (SettingsShown) -> Boolean = { true },
    controlledBy: String? = null,
    possible: (SettingsShown) -> Boolean = { true },
    words: String? = null,
) = SettingEntry(this, row, title, detail, shown, controlledBy, possible, words)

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

private val ENTRY_OF_ROW = SETTING_ENTRIES.associateBy { it.row }

/** 焦点 key 是 [row] 的那一行，页面上照它写标题和说明。 */
internal fun settingEntry(row: String): SettingEntry = ENTRY_OF_ROW.getValue(row)

private fun audioEntries(): List<SettingEntry> = with(SettingsCategory.AUDIO) {
    listOf(
        row("audioLanguage", R.string.settings_audio_language, R.string.settings_audio_language_detail),
        row(
            "passthrough",
            R.string.settings_passthrough,
            R.string.settings_passthrough_description,
            words = "AC-3 E-AC-3 DTS-HD TrueHD",
        ),
        row("dolbyDigitalOutput", R.string.settings_dolby_digital, R.string.settings_dolby_digital_detail),
        row("pcmChannels", R.string.settings_pcm_channels, R.string.settings_pcm_channels_detail),
        row(
            "fullDepthAudio",
            R.string.settings_full_depth_audio,
            R.string.settings_full_depth_audio_detail,
            words = "24-bit FLAC TrueHD",
        ),
        row("leadingSilence", R.string.settings_leading_silence, R.string.settings_leading_silence_detail),
        row("dialogueBoost", R.string.settings_dialogue_boost, R.string.settings_dialogue_boost_detail),
        row("volumeLeveling", R.string.settings_volume_leveling, R.string.settings_volume_leveling_detail),
        row("nightMode", R.string.settings_night_mode, R.string.settings_night_mode_detail),
        row("soundTest", R.string.settings_sound_test, R.string.settings_sound_test_detail),
    )
}

private fun subtitleEntries(): List<SettingEntry> = with(SettingsCategory.SUBTITLES) {
    val shows: (SettingsShown) -> Boolean = { it.playback.languages.subtitle != LanguagePreference.SUBTITLES_OFF }
    listOf(
        row("subtitleLanguage", R.string.settings_subtitle_language, R.string.settings_subtitle_language_detail),
        row(
            "hideOtherSubtitles",
            R.string.settings_hide_other_subtitles,
            R.string.settings_hide_other_subtitles_detail,
            { it.playback.languages.subtitle != null && shows(it) },
            "subtitleLanguage",
        ),
        row(
            "understoodLanguages",
            R.string.settings_understood_languages,
            R.string.settings_understood_languages_detail,
            shows,
            "subtitleLanguage",
        ),
        row(
            "subtitleKeywords",
            R.string.settings_subtitle_keywords,
            R.string.settings_subtitle_keywords_detail,
            shows,
            "subtitleLanguage",
        ),
        row(
            "subtitlesInBlackBar",
            R.string.settings_subtitles_in_black_bar,
            R.string.settings_subtitles_in_black_bar_detail,
        ),
        row("alignSubtitles", R.string.settings_align_subtitles, R.string.settings_align_subtitles_detail),
        row(
            "secondarySubtitlePosition",
            R.string.settings_secondary_subtitle_position,
            R.string.settings_secondary_subtitle_position_detail,
        ),
        row("subtitleResolution", R.string.settings_subtitle_resolution, R.string.settings_subtitle_resolution_detail),
        row("textSubtitleStyle", R.string.settings_text_subtitle_style),
        row("fonts", R.string.settings_fonts, R.string.settings_fonts_detail),
    )
}

private fun remoteEntries(): List<SettingEntry> = with(SettingsCategory.REMOTE) {
    listOf(
        row("remoteKeys", R.string.settings_remote_keys, R.string.settings_remote_keys_detail),
        row("keyHelp", R.string.settings_key_help, R.string.settings_key_help_detail),
        row("seekBack", R.string.settings_seek_back, R.string.settings_seek_back_description),
        row("seekForward", R.string.settings_seek_forward, R.string.settings_seek_forward_description),
        row("seekStep", R.string.settings_seek_step, R.string.settings_seek_step_description),
        row("fasterSeeking", R.string.settings_faster_seeking, R.string.settings_faster_seeking_detail),
    )
}

private fun aboutEntries(): List<SettingEntry> = with(SettingsCategory.ABOUT) {
    listOf(
        row("updateCheck", R.string.settings_update_check),
        row("updateAuto", R.string.settings_update_auto, R.string.settings_update_auto_detail, { it.updates }),
        row(
            "updateTest",
            R.string.settings_update_test_channel,
            R.string.settings_update_test_channel_detail,
            { it.updates },
        ),
        row(SettingsDestination.DOWNLOAD_MIRROR.name, R.string.settings_mirror, R.string.settings_mirror_detail),
        row(
            "errorReports",
            R.string.settings_error_reports,
            R.string.settings_error_reports_detail,
            { it.errorReports },
        ),
        row("resetSettings", R.string.settings_reset, R.string.settings_reset_detail),
        row("guide", R.string.settings_guide, R.string.settings_guide_detail),
    ) + ABOUT_LINKS.map { row(it.destination.name, it.title, it.detail) }
}
