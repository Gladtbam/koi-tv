package io.github.gladtbam.koi.feature.settings.category

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.gladtbam.koi.core.data.PlaybackSettings
import io.github.gladtbam.koi.core.model.LoadingDisplay
import io.github.gladtbam.koi.core.model.PlayingClock
import io.github.gladtbam.koi.core.ui.FocusMemory
import io.github.gladtbam.koi.core.ui.R as UiR
import io.github.gladtbam.koi.core.ui.loadingDisplayText
import io.github.gladtbam.koi.feature.settings.R
import io.github.gladtbam.koi.feature.settings.SettingsDestination

/** 播放时画面上显示什么的几行：暂停时的片名和简介，控制栏，时钟，网速。 */
internal fun LazyListScope.onScreenRows(
    playback: PlaybackSettings,
    onChange: ((PlaybackSettings) -> PlaybackSettings) -> Unit,
    onOpen: (SettingsDestination) -> Unit,
    focusMemory: FocusMemory,
) {
    item(key = "pauseInfo") {
        SwitchSettingRow(
            title = stringResource(R.string.settings_pause_info),
            // 控制栏一直显示时，要先收起它
            detail = stringResource(
                if (playback.controlBarSeconds == 0) {
                    R.string.settings_pause_info_detail_controls_stay
                } else {
                    R.string.settings_pause_info_detail
                },
            ),
            checked = playback.pauseInfo,
            onChange = { enabled -> onChange { it.copy(pauseInfo = enabled) } },
            modifier = Modifier.settingRow(focusMemory, "pauseInfo"),
        )
    }
    item(key = "newEpisodeTitle") {
        SwitchSettingRow(
            title = stringResource(R.string.settings_new_episode_title),
            detail = stringResource(R.string.settings_new_episode_title_detail),
            checked = playback.newEpisodeTitle,
            onChange = { enabled -> onChange { it.copy(newEpisodeTitle = enabled) } },
            modifier = Modifier.settingRow(focusMemory, "newEpisodeTitle"),
        )
    }
    item(key = "controlBar") {
        LinkSettingRow(
            title = stringResource(R.string.control_bar_title),
            detail = stringResource(R.string.control_bar_detail),
            onClick = { onOpen(SettingsDestination.CONTROL_BAR) },
            modifier = Modifier.settingRow(focusMemory, "controlBar"),
        )
    }
    item(key = "playingClock") {
        OptionSettingRow(
            title = stringResource(R.string.settings_playing_clock),
            options = PlayingClock.entries,
            selected = playback.playingClock,
            text = ::playingClockText,
            onSelect = { clock -> onChange { it.copy(playingClock = clock) } },
            modifier = Modifier.settingRow(focusMemory, "playingClock"),
        )
    }
    item(key = "loadingDisplay") {
        OptionSettingRow(
            title = stringResource(UiR.string.ui_loading_display),
            options = LoadingDisplay.entries,
            selected = playback.loadingDisplay,
            text = ::loadingDisplayText,
            onSelect = { display -> onChange { it.copy(loadingDisplay = display) } },
            modifier = Modifier.settingRow(focusMemory, "loadingDisplay"),
        )
    }
}
