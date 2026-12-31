package io.github.gladtbam.koi.feature.settings.category

import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.gladtbam.koi.core.data.LanguagePreference
import io.github.gladtbam.koi.core.model.DialogueBoost
import io.github.gladtbam.koi.core.model.LeadingSilence
import io.github.gladtbam.koi.core.model.PassthroughFormat
import io.github.gladtbam.koi.core.model.PassthroughMode
import io.github.gladtbam.koi.core.model.PcmChannels
import io.github.gladtbam.koi.core.ui.ChoiceSettingRow
import io.github.gladtbam.koi.core.ui.FocusMemory
import io.github.gladtbam.koi.core.ui.dialogueBoostText
import io.github.gladtbam.koi.core.ui.languageDisplayName
import io.github.gladtbam.koi.feature.settings.R
import io.github.gladtbam.koi.feature.settings.SettingsDestination
import io.github.gladtbam.koi.feature.settings.SettingsViewModel
import io.github.gladtbam.koi.player.engine.pcmChannelChoices

/** “音频”：音轨语言、直通和声音处理。 */
@Composable
internal fun AudioSettingsPage(
    viewModel: SettingsViewModel,
    focusMemory: FocusMemory,
    onOpen: (SettingsDestination) -> Unit,
    modifier: Modifier = Modifier,
    device: DeviceOptionsViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val reportedChannels by device.maxPcmChannels.collectAsStateWithLifecycle()
    val passthrough = uiState.playback.audioPassthrough
    SettingsPage(stringResource(R.string.settings_audio), focusMemory, modifier) {
        item {
            ChoiceSettingRow(
                title = stringResource(R.string.settings_audio_language),
                value = preferredLanguageText(uiState.playback.languages.audio),
                options = listOf(null) + LanguagePreference.AUDIO_LANGUAGES,
                isSelected = { it == uiState.playback.languages.audio },
                label = { preferredLanguageText(it) },
                onSelect = { value ->
                    viewModel.updatePlayback { it.copy(languages = it.languages.copy(audio = value)) }
                },
                panelDescription = stringResource(R.string.settings_audio_language_detail),
                modifier = Modifier.settingRow(focusMemory, "audioLanguage", isDefault = true),
            )
        }
        item {
            OptionSettingRow(
                title = stringResource(R.string.settings_passthrough),
                options = PassthroughMode.entries,
                selected = passthrough.mode,
                text = ::passthroughModeText,
                onSelect = { mode ->
                    viewModel.updatePlayback { it.copy(audioPassthrough = it.audioPassthrough.copy(mode = mode)) }
                },
                panelDescription = stringResource(R.string.settings_passthrough_description),
                modifier = Modifier.settingRow(focusMemory, "passthrough"),
            )
        }
        // 选了按格式时再列出每种格式的开关
        if (passthrough.mode == PassthroughMode.CUSTOM) {
            items(PassthroughFormat.entries, key = { "passthrough/$it" }) { format ->
                SwitchSettingRow(
                    title = stringResource(R.string.settings_passthrough_format, passthroughFormatText(format)),
                    checked = passthrough.isSelected(format),
                    onChange = { selected ->
                        viewModel.updatePlayback {
                            it.copy(audioPassthrough = it.audioPassthrough.withSelected(format, selected))
                        }
                    },
                    modifier = Modifier.settingRow(focusMemory, "passthrough/$format"),
                )
            }
        }
        item {
            val ac3Allowed = passthrough.allows(PassthroughFormat.AC3)
            SwitchSettingRow(
                title = stringResource(R.string.settings_dolby_digital),
                detail = stringResource(
                    if (ac3Allowed) R.string.settings_dolby_digital_detail else R.string.settings_dolby_digital_ac3_off,
                ),
                checked = uiState.playback.dolbyDigitalOutput,
                onChange = { enabled -> viewModel.updatePlayback { it.copy(dolbyDigitalOutput = enabled) } },
                modifier = Modifier.settingRow(focusMemory, "dolbyDigitalOutput"),
            )
        }
        item {
            // 设备报告几个声道还没问到时先都列出来，不然已经选了 5.1 的会闪一下“自动”
            val options = pcmChannelChoices(reportedChannels ?: Int.MAX_VALUE)
            val selected = uiState.playback.pcmChannels.takeIf { it in options } ?: PcmChannels.AUTO
            ChoiceSettingRow(
                title = stringResource(R.string.settings_pcm_channels),
                value = pcmChannelsText(selected),
                options = options,
                isSelected = { it == selected },
                label = { pcmChannelsText(it) },
                optionDetail = { option ->
                    reportedChannels?.takeIf {
                        option == PcmChannels.AUTO
                    }?.let { stringResource(R.string.settings_pcm_channels_reported, it) }
                },
                onSelect = { channels -> viewModel.updatePlayback { it.copy(pcmChannels = channels) } },
                detail = if (selected == PcmChannels.STEREO) {
                    stringResource(R.string.settings_pcm_channels_stereo_detail)
                } else {
                    null
                },
                panelDescription = stringResource(R.string.settings_pcm_channels_detail),
                modifier = Modifier.settingRow(focusMemory, "pcmChannels"),
            )
        }
        item {
            SwitchSettingRow(
                title = stringResource(R.string.settings_full_depth_audio),
                detail = stringResource(R.string.settings_full_depth_audio_detail),
                checked = uiState.playback.fullDepthAudio,
                onChange = { enabled -> viewModel.updatePlayback { it.copy(fullDepthAudio = enabled) } },
                modifier = Modifier.settingRow(focusMemory, "fullDepthAudio"),
            )
        }
        item {
            ChoiceSettingRow(
                title = stringResource(R.string.settings_leading_silence),
                value = leadingSilenceText(uiState.playback.leadingSilence),
                options = LeadingSilence.entries,
                isSelected = { it == uiState.playback.leadingSilence },
                label = { leadingSilenceText(it) },
                onSelect = { silence -> viewModel.updatePlayback { it.copy(leadingSilence = silence) } },
                panelDescription = stringResource(R.string.settings_leading_silence_detail),
                modifier = Modifier.settingRow(focusMemory, "leadingSilence"),
            )
        }
        item {
            ChoiceSettingRow(
                title = stringResource(R.string.settings_dialogue_boost),
                value = dialogueBoostText(uiState.playback.dialogueBoost),
                options = DialogueBoost.entries,
                isSelected = { it == uiState.playback.dialogueBoost },
                label = { dialogueBoostText(it) },
                onSelect = { level -> viewModel.updatePlayback { it.copy(dialogueBoost = level) } },
                panelDescription = stringResource(R.string.settings_dialogue_boost_detail),
                modifier = Modifier.settingRow(focusMemory, "dialogueBoost"),
            )
        }
        item {
            SwitchSettingRow(
                title = stringResource(R.string.settings_volume_leveling),
                detail = stringResource(R.string.settings_volume_leveling_detail),
                checked = uiState.playback.volumeLeveling,
                onChange = { enabled -> viewModel.updatePlayback { it.copy(volumeLeveling = enabled) } },
                modifier = Modifier.settingRow(focusMemory, "volumeLeveling"),
            )
        }
        item {
            SwitchSettingRow(
                title = stringResource(R.string.settings_night_mode),
                detail = stringResource(R.string.settings_night_mode_detail),
                checked = uiState.playback.nightMode,
                onChange = { enabled -> viewModel.updatePlayback { it.copy(nightMode = enabled) } },
                modifier = Modifier.settingRow(focusMemory, "nightMode"),
            )
        }
        item {
            LinkSettingRow(
                title = stringResource(R.string.settings_sound_test),
                detail = stringResource(R.string.settings_sound_test_detail),
                onClick = { onOpen(SettingsDestination.SOUND_TEST) },
                modifier = Modifier.settingRow(focusMemory, "soundTest"),
            )
        }
    }
}

private fun passthroughModeText(mode: PassthroughMode): Pair<Int, Int> = when (mode) {
    PassthroughMode.AUTO -> R.string.settings_passthrough_auto to R.string.settings_passthrough_auto_detail
    PassthroughMode.OFF -> R.string.settings_passthrough_off to R.string.settings_passthrough_off_detail
    PassthroughMode.CUSTOM -> R.string.settings_passthrough_custom to R.string.settings_passthrough_custom_detail
}

@Composable
private fun pcmChannelsText(channels: PcmChannels): String = when (channels) {
    PcmChannels.AUTO -> stringResource(R.string.settings_pcm_channels_auto)
    PcmChannels.STEREO -> stringResource(R.string.settings_pcm_channels_stereo)
    PcmChannels.SURROUND_5_1 -> "5.1"
}

@Composable
private fun leadingSilenceText(silence: LeadingSilence): String = when (silence) {
    LeadingSilence.OFF -> stringResource(R.string.settings_leading_silence_off)
    LeadingSilence.HALF_SECOND -> stringResource(R.string.settings_leading_silence_half)
    LeadingSilence.ONE_SECOND -> stringResource(R.string.settings_leading_silence_one)
    LeadingSilence.TWO_SECONDS -> stringResource(R.string.settings_leading_silence_two)
}

/** DTS 和 TrueHD 是技术名词，不翻译。 */
@Composable
private fun passthroughFormatText(format: PassthroughFormat): String = when (format) {
    PassthroughFormat.AC3 -> stringResource(R.string.settings_passthrough_ac3)
    PassthroughFormat.E_AC3 -> stringResource(R.string.settings_passthrough_eac3)
    PassthroughFormat.DTS -> "DTS"
    PassthroughFormat.DTS_HD -> "DTS-HD"
    PassthroughFormat.TRUEHD -> "TrueHD"
}

/** 首选的音轨或字幕语言；null 是按服务器的选择。 */
@Composable
internal fun preferredLanguageText(language: String?): String =
    languageDisplayName(language, LocalConfiguration.current.locales[0])
        ?: stringResource(R.string.settings_language_server)
