package io.github.gladtbam.koi.feature.settings.search

import io.github.gladtbam.koi.core.ui.R as UiR
import io.github.gladtbam.koi.feature.settings.R
import io.github.gladtbam.koi.feature.settings.SettingsCategory

internal fun playbackEntries(): List<SettingEntry> = with(SettingsCategory.PLAYBACK) {
    val atNight: (SettingsShown) -> Boolean = { it.playback.nightSchedule.enabled }
    listOf(
        row("autoFrameRate", R.string.settings_auto_frame_rate, R.string.settings_auto_frame_rate_detail),
        row("matchResolution", R.string.settings_match_resolution, R.string.settings_match_resolution_detail),
        row("autoPlayNext", R.string.settings_auto_play_next, R.string.settings_auto_play_next_detail),
        row("skipSpecials", R.string.settings_skip_specials, R.string.settings_skip_specials_detail),
        row(
            "autoPlayCollection",
            R.string.settings_auto_play_collection,
            R.string.settings_auto_play_collection_detail,
        ),
        row("suggestAfterPlay", R.string.settings_suggest_after_play, R.string.settings_suggest_after_play_detail),
        row("skipIntro", R.string.settings_skip_intro),
        row("firstIntro", R.string.settings_first_intro, R.string.settings_first_intro_detail),
        row("skipOutro", R.string.settings_skip_outro, R.string.settings_skip_outro_detail),
        row("skipPreview", R.string.settings_skip_preview),
        row("recognizeOpenings", R.string.settings_recognize_openings, R.string.settings_recognize_openings_detail),
        row("resumeRewind", R.string.settings_resume_rewind, R.string.settings_resume_rewind_description),
        row("pauseInfo", R.string.settings_pause_info, R.string.settings_pause_info_detail),
        row("newEpisodeTitle", R.string.settings_new_episode_title, R.string.settings_new_episode_title_detail),
        row("controlBar", R.string.control_bar_title, R.string.control_bar_detail),
        row("playingClock", R.string.settings_playing_clock),
        row("loadingDisplay", UiR.string.ui_loading_display, UiR.string.ui_loading_display_detail),
        row("nightSchedule", R.string.settings_night_schedule, R.string.settings_night_schedule_detail),
        row("nightStart", R.string.settings_night_start, null, atNight, "nightSchedule"),
        row("nightEnd", R.string.settings_night_end, null, atNight, "nightSchedule"),
        row("nightBrightness", R.string.settings_night_brightness, null, atNight, "nightSchedule"),
        row(
            "nightSound",
            R.string.settings_night_sound,
            R.string.settings_night_sound_detail,
            atNight,
            "nightSchedule",
        ),
        row("defaultQuality", R.string.settings_default_quality, R.string.settings_default_quality_detail),
        row("awayQuality", R.string.settings_away_quality, R.string.settings_away_quality_detail),
        row(
            "lowerQualityOnSlowNetwork",
            R.string.settings_lower_quality_on_slow_network,
            R.string.settings_lower_quality_on_slow_network_detail,
        ),
        row("bufferSize", R.string.settings_buffer_size, R.string.settings_buffer_size_detail, { it.bufferSizes }),
        row("bufferToStorage", R.string.settings_buffer_to_storage),
        row(
            "bufferVolume",
            R.string.settings_buffer_place,
            R.string.settings_buffer_place_detail,
            shown = { it.playback.bufferToStorage && it.bufferPlaces },
            controlledBy = "bufferToStorage",
            possible = { it.bufferPlaces },
        ),
        row("hdrVideo", R.string.settings_hdr_video, R.string.settings_hdr_video_detail),
        row("castReceiver", R.string.settings_cast_receiver, R.string.settings_cast_receiver_detail),
        row("decodeRecords", R.string.settings_decode_records),
    )
}
