package io.github.gladtbam.koi.feature.settings.search

import io.github.gladtbam.koi.core.ui.R as UiR
import io.github.gladtbam.koi.feature.settings.R
import io.github.gladtbam.koi.feature.settings.SettingsCategory

internal fun playbackEntries(): List<SettingEntry> {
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
        SettingEntry(
            SettingsCategory.PLAYBACK,
            "newEpisodeTitle",
            R.string.settings_new_episode_title,
            R.string.settings_new_episode_title_detail,
        ),
        SettingEntry(
            SettingsCategory.PLAYBACK,
            "controlBar",
            R.string.control_bar_title,
            R.string.control_bar_detail,
        ),
        SettingEntry(SettingsCategory.PLAYBACK, "playingClock", R.string.settings_playing_clock),
        SettingEntry(
            SettingsCategory.PLAYBACK,
            "loadingDisplay",
            UiR.string.ui_loading_display,
            UiR.string.ui_loading_display_detail,
        ),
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
