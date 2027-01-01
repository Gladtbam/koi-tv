package io.github.gladtbam.koi.feature.settings.category

import android.text.format.Formatter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.gladtbam.koi.core.model.BufferSize
import io.github.gladtbam.koi.core.model.HdrVideoMode
import io.github.gladtbam.koi.core.model.PlayingClock
import io.github.gladtbam.koi.core.model.SkipMode
import io.github.gladtbam.koi.core.model.StreamQuality
import io.github.gladtbam.koi.core.ui.ChoiceSettingRow
import io.github.gladtbam.koi.core.ui.FocusMemory
import io.github.gladtbam.koi.core.ui.streamQualityText
import io.github.gladtbam.koi.feature.settings.R
import io.github.gladtbam.koi.feature.settings.SettingsViewModel

/** “播放”：显示模式、连续播放、跳过片段、画质和解码。 */
@Composable
internal fun PlaybackSettingsPage(
    viewModel: SettingsViewModel,
    focusMemory: FocusMemory,
    modifier: Modifier = Modifier,
    device: DeviceOptionsViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val internalBytes by device.storageBufferBytes.collectAsStateWithLifecycle()
    val volumes by device.bufferPlaces.volumes.collectAsStateWithLifecycle()
    SettingsPage(stringResource(R.string.settings_playback), focusMemory, modifier) {
        item {
            SwitchSettingRow(
                title = stringResource(R.string.settings_auto_frame_rate),
                detail = stringResource(R.string.settings_auto_frame_rate_detail),
                checked = uiState.playback.autoFrameRate,
                onChange = { enabled -> viewModel.updatePlayback { it.copy(autoFrameRate = enabled) } },
                modifier = Modifier.settingRow(focusMemory, "autoFrameRate", isDefault = true),
            )
        }
        item {
            SwitchSettingRow(
                title = stringResource(R.string.settings_match_resolution),
                detail = stringResource(R.string.settings_match_resolution_detail),
                checked = uiState.playback.matchResolution,
                onChange = { enabled -> viewModel.updatePlayback { it.copy(matchResolution = enabled) } },
                modifier = Modifier.settingRow(focusMemory, "matchResolution"),
            )
        }
        item {
            SwitchSettingRow(
                title = stringResource(R.string.settings_auto_play_next),
                detail = stringResource(R.string.settings_auto_play_next_detail),
                checked = uiState.playback.autoPlayNext,
                onChange = { enabled -> viewModel.updatePlayback { it.copy(autoPlayNext = enabled) } },
                modifier = Modifier.settingRow(focusMemory, "autoPlayNext"),
            )
        }
        item {
            SwitchSettingRow(
                title = stringResource(R.string.settings_skip_specials),
                detail = stringResource(R.string.settings_skip_specials_detail),
                checked = uiState.playback.skipSpecials,
                onChange = { enabled -> viewModel.updatePlayback { it.copy(skipSpecials = enabled) } },
                modifier = Modifier.settingRow(focusMemory, "skipSpecials"),
            )
        }
        item {
            SwitchSettingRow(
                title = stringResource(R.string.settings_auto_play_collection),
                detail = stringResource(R.string.settings_auto_play_collection_detail),
                checked = uiState.playback.autoPlayCollection,
                onChange = { enabled -> viewModel.updatePlayback { it.copy(autoPlayCollection = enabled) } },
                modifier = Modifier.settingRow(focusMemory, "autoPlayCollection"),
            )
        }
        item {
            SwitchSettingRow(
                title = stringResource(R.string.settings_suggest_after_play),
                detail = stringResource(R.string.settings_suggest_after_play_detail),
                checked = uiState.playback.suggestAfterPlay,
                onChange = { enabled -> viewModel.updatePlayback { it.copy(suggestAfterPlay = enabled) } },
                modifier = Modifier.settingRow(focusMemory, "suggestAfterPlay"),
            )
        }
        item {
            OptionSettingRow(
                title = stringResource(R.string.settings_skip_intro),
                options = SkipMode.entries,
                selected = uiState.playback.skipPreferences.intro,
                text = ::skipModeText,
                onSelect = { mode ->
                    viewModel.updatePlayback { it.copy(skipPreferences = it.skipPreferences.copy(intro = mode)) }
                },
                modifier = Modifier.settingRow(focusMemory, "skipIntro"),
            )
        }
        item {
            SwitchSettingRow(
                title = stringResource(R.string.settings_first_intro),
                detail = stringResource(R.string.settings_first_intro_detail),
                checked = uiState.playback.skipPreferences.askInFirstEpisode,
                onChange = { enabled ->
                    viewModel.updatePlayback {
                        it.copy(skipPreferences = it.skipPreferences.copy(askInFirstEpisode = enabled))
                    }
                },
                modifier = Modifier.settingRow(focusMemory, "firstIntro"),
            )
        }
        item {
            OptionSettingRow(
                title = stringResource(R.string.settings_skip_outro),
                options = SkipMode.entries,
                selected = uiState.playback.skipPreferences.outro,
                text = ::skipModeText,
                onSelect = { mode ->
                    viewModel.updatePlayback { it.copy(skipPreferences = it.skipPreferences.copy(outro = mode)) }
                },
                modifier = Modifier.settingRow(focusMemory, "skipOutro"),
                panelDescription = stringResource(R.string.settings_skip_outro_detail),
            )
        }
        item {
            OptionSettingRow(
                title = stringResource(R.string.settings_skip_preview),
                options = SkipMode.entries,
                selected = uiState.playback.skipPreferences.preview,
                text = ::skipModeText,
                onSelect = { mode ->
                    viewModel.updatePlayback { it.copy(skipPreferences = it.skipPreferences.copy(preview = mode)) }
                },
                modifier = Modifier.settingRow(focusMemory, "skipPreview"),
            )
        }
        item {
            SwitchSettingRow(
                title = stringResource(R.string.settings_recognize_openings),
                detail = stringResource(R.string.settings_recognize_openings_detail),
                checked = uiState.playback.recognizeOpenings,
                onChange = { enabled -> viewModel.updatePlayback { it.copy(recognizeOpenings = enabled) } },
                modifier = Modifier.settingRow(focusMemory, "recognizeOpenings"),
            )
        }
        item {
            SecondsSettingRow(
                title = stringResource(R.string.settings_resume_rewind),
                seconds = uiState.playback.resumeRewindSeconds,
                onSelect = { seconds -> viewModel.updatePlayback { it.copy(resumeRewindSeconds = seconds) } },
                description = stringResource(R.string.settings_resume_rewind_description),
                modifier = Modifier.settingRow(focusMemory, "resumeRewind"),
                options = RESUME_REWIND_OPTIONS,
                zeroText = stringResource(R.string.settings_resume_rewind_off),
            )
        }
        item {
            SwitchSettingRow(
                title = stringResource(R.string.settings_pause_info),
                detail = stringResource(R.string.settings_pause_info_detail),
                checked = uiState.playback.pauseInfo,
                onChange = { enabled -> viewModel.updatePlayback { it.copy(pauseInfo = enabled) } },
                modifier = Modifier.settingRow(focusMemory, "pauseInfo"),
            )
        }
        item {
            OptionSettingRow(
                title = stringResource(R.string.settings_playing_clock),
                options = PlayingClock.entries,
                selected = uiState.playback.playingClock,
                text = ::playingClockText,
                onSelect = { clock -> viewModel.updatePlayback { it.copy(playingClock = clock) } },
                modifier = Modifier.settingRow(focusMemory, "playingClock"),
            )
        }
        nightRows(
            uiState.playback.nightSchedule,
            onChange = { change -> viewModel.updatePlayback { it.copy(nightSchedule = change(it.nightSchedule)) } },
            focusMemory,
        )
        item {
            ChoiceSettingRow(
                title = stringResource(R.string.settings_default_quality),
                value = streamQualityText(uiState.playback.defaultQuality),
                options = StreamQuality.entries,
                isSelected = { it == uiState.playback.defaultQuality },
                label = { streamQualityText(it) },
                onSelect = { quality -> viewModel.updatePlayback { it.copy(defaultQuality = quality) } },
                panelDescription = stringResource(R.string.settings_default_quality_detail),
                modifier = Modifier.settingRow(focusMemory, "defaultQuality"),
            )
        }
        item {
            val same = stringResource(R.string.settings_away_quality_same)
            ChoiceSettingRow(
                title = stringResource(R.string.settings_away_quality),
                value = uiState.playback.awayQuality?.let { streamQualityText(it) } ?: same,
                options = listOf(null) + StreamQuality.entries,
                isSelected = { it == uiState.playback.awayQuality },
                label = { quality -> quality?.let { streamQualityText(it) } ?: same },
                onSelect = { quality -> viewModel.updatePlayback { it.copy(awayQuality = quality) } },
                panelDescription = stringResource(R.string.settings_away_quality_detail),
                modifier = Modifier.settingRow(focusMemory, "awayQuality"),
            )
        }
        item {
            SwitchSettingRow(
                title = stringResource(R.string.settings_lower_quality_on_slow_network),
                detail = stringResource(R.string.settings_lower_quality_on_slow_network_detail),
                checked = uiState.playback.lowerQualityOnSlowNetwork,
                onChange = { enabled -> viewModel.updatePlayback { it.copy(lowerQualityOnSlowNetwork = enabled) } },
                modifier = Modifier.settingRow(focusMemory, "lowerQualityOnSlowNetwork"),
            )
        }
        // 内存小的设备只有自动，不用列出来
        if (device.bufferSizes.size > 1) {
            item {
                val selected = uiState.playback.bufferSize.takeIf { it in device.bufferSizes } ?: BufferSize.AUTO
                ChoiceSettingRow(
                    title = stringResource(R.string.settings_buffer_size),
                    value = stringResource(
                        R.string.settings_buffer_value,
                        bufferSizeText(selected),
                        device.bufferSizes.getValue(selected),
                    ),
                    options = device.bufferSizes.keys.toList(),
                    isSelected = { it == selected },
                    label = { bufferSizeText(it) },
                    optionDetail = { "${device.bufferSizes.getValue(it)} MB" },
                    onSelect = { size -> viewModel.updatePlayback { it.copy(bufferSize = size) } },
                    panelDescription = stringResource(R.string.settings_buffer_size_detail),
                    modifier = Modifier.settingRow(focusMemory, "bufferSize"),
                )
            }
        }
        item {
            SwitchSettingRow(
                title = stringResource(R.string.settings_buffer_to_storage),
                detail = when {
                    // 放在 U 盘上时能用多少，写在“缓冲位置”里
                    uiState.playback.bufferVolume != null ->
                        stringResource(R.string.settings_buffer_to_storage_detail_volume)
                    internalBytes == 0L -> stringResource(R.string.settings_buffer_to_storage_no_space)
                    else -> stringResource(
                        R.string.settings_buffer_to_storage_detail,
                        internalBytes?.let { Formatter.formatShortFileSize(LocalContext.current, it) } ?: "…",
                    )
                },
                checked = uiState.playback.bufferToStorage,
                onChange = { enabled -> viewModel.updatePlayback { it.copy(bufferToStorage = enabled) } },
                modifier = Modifier.settingRow(focusMemory, "bufferToStorage"),
            )
        }
        if (uiState.playback.bufferToStorage && offersBufferPlaces(volumes, uiState.playback.bufferVolume)) {
            item {
                BufferPlaceRow(
                    places = device.bufferPlaces,
                    connected = volumes.orEmpty(),
                    selected = uiState.playback.bufferVolume,
                    internalBytes = internalBytes,
                    onSave = { volume -> viewModel.updatePlayback { it.copy(bufferVolume = volume) } },
                    modifier = Modifier.settingRow(focusMemory, "bufferVolume"),
                )
            }
        }
        item {
            // 账号不能转码视频时交给服务器这一项不起作用，当作自动
            val modes = HdrVideoMode.entries.filter { uiState.canTranscodeVideo || it != HdrVideoMode.SDR_ON_SERVER }
            OptionSettingRow(
                title = stringResource(R.string.settings_hdr_video),
                options = modes,
                selected = uiState.playback.hdrVideo.takeIf { it in modes } ?: HdrVideoMode.AUTO,
                text = ::hdrVideoText,
                onSelect = { mode -> viewModel.updatePlayback { it.copy(hdrVideo = mode) } },
                panelDescription = stringResource(R.string.settings_hdr_video_detail),
                modifier = Modifier.settingRow(focusMemory, "hdrVideo"),
            )
        }
        item {
            SwitchSettingRow(
                title = stringResource(R.string.settings_cast_receiver),
                detail = stringResource(R.string.settings_cast_receiver_detail),
                checked = uiState.playback.castReceiver,
                onChange = viewModel::setCastReceiver,
                modifier = Modifier.settingRow(focusMemory, "castReceiver"),
            )
        }
        item {
            val records = uiState.playback.slowSoftwareDecoding.size
            LinkSettingRow(
                title = stringResource(R.string.settings_decode_records),
                detail = when {
                    records > 0 && uiState.canTranscodeVideo ->
                        pluralStringResource(R.plurals.settings_decode_records_count, records, records)
                    records > 0 -> pluralStringResource(R.plurals.settings_decode_records_count_local, records, records)
                    uiState.canTranscodeVideo -> stringResource(R.string.settings_decode_records_empty)
                    else -> stringResource(R.string.settings_decode_records_empty_local)
                },
                // 没有记录时没什么可清除的。不禁用：清除后这一行还有焦点，禁用了焦点会跳走
                onClick = { if (records > 0) viewModel.updatePlayback { it.copy(slowSoftwareDecoding = emptySet()) } },
                modifier = Modifier.settingRow(focusMemory, "decodeRecords"),
            )
        }
    }
}

/** “续播时后退”可以选的秒数，0 是不退。 */
private val RESUME_REWIND_OPTIONS = listOf(0, 5, 10, 30)

@Composable
private fun bufferSizeText(size: BufferSize): String = stringResource(
    when (size) {
        BufferSize.AUTO -> R.string.settings_buffer_auto
        BufferSize.LARGE -> R.string.settings_buffer_large
        BufferSize.MAX -> R.string.settings_buffer_max
    },
)

private fun skipModeText(mode: SkipMode): Pair<Int, Int> = when (mode) {
    SkipMode.ASK -> R.string.settings_skip_ask to R.string.settings_skip_ask_detail
    SkipMode.AUTO -> R.string.settings_skip_auto to R.string.settings_skip_auto_detail
    SkipMode.NEVER -> R.string.settings_skip_never to R.string.settings_skip_never_detail
}

private fun playingClockText(clock: PlayingClock): Pair<Int, Int> = when (clock) {
    PlayingClock.OFF -> R.string.settings_playing_clock_off to R.string.settings_playing_clock_off_detail
    PlayingClock.ON_THE_HOUR -> R.string.settings_playing_clock_hour to R.string.settings_playing_clock_hour_detail
    PlayingClock.ALWAYS -> R.string.settings_playing_clock_always to R.string.settings_playing_clock_always_detail
}

private fun hdrVideoText(mode: HdrVideoMode): Pair<Int, Int> = when (mode) {
    HdrVideoMode.AUTO -> R.string.hdr_video_auto to R.string.hdr_video_auto_detail
    HdrVideoMode.ORIGINAL -> R.string.hdr_video_original to R.string.hdr_video_original_detail
    HdrVideoMode.SDR_ON_DEVICE -> R.string.hdr_video_device to R.string.hdr_video_device_detail
    HdrVideoMode.SDR_ON_SERVER -> R.string.hdr_video_sdr to R.string.hdr_video_sdr_detail
}
