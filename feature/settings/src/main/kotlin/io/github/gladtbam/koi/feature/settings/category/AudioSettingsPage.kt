package io.github.gladtbam.koi.feature.settings.category

import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.gladtbam.koi.core.data.LanguagePreference
import io.github.gladtbam.koi.core.model.DialogueBoost
import io.github.gladtbam.koi.core.model.PassthroughFormat
import io.github.gladtbam.koi.core.model.PassthroughMode
import io.github.gladtbam.koi.core.ui.ChoiceSettingRow
import io.github.gladtbam.koi.core.ui.dialogueBoostText
import io.github.gladtbam.koi.core.ui.languageDisplayName
import io.github.gladtbam.koi.core.ui.rememberFocusMemory
import io.github.gladtbam.koi.feature.settings.R
import io.github.gladtbam.koi.feature.settings.SettingsViewModel

/** “音频”：音轨语言、直通和声音处理。 */
@Composable
internal fun AudioSettingsPage(viewModel: SettingsViewModel, modifier: Modifier = Modifier) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val passthrough = uiState.audioPassthrough
    val focusMemory = rememberFocusMemory()
    SettingsPage(stringResource(R.string.settings_audio), focusMemory, modifier) {
        item {
            ChoiceSettingRow(
                title = stringResource(R.string.settings_audio_language),
                value = preferredLanguageText(uiState.languages.audio),
                options = listOf(null) + LanguagePreference.AUDIO_LANGUAGES,
                isSelected = { it == uiState.languages.audio },
                label = { preferredLanguageText(it) },
                onSelect = { viewModel.setLanguages(uiState.languages.copy(audio = it)) },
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
                onSelect = { mode -> viewModel.updateAudioPassthrough { it.copy(mode = mode) } },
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
                    onChange = { selected -> viewModel.updateAudioPassthrough { it.withSelected(format, selected) } },
                    modifier = Modifier.settingRow(focusMemory, "passthrough/$format"),
                )
            }
        }
        item {
            val ac3Allowed = passthrough.allows(PassthroughFormat.AC3)
            SwitchSettingRow(
                title = stringResource(R.string.settings_dolby_digital),
                detail = stringResource(if (ac3Allowed) R.string.settings_dolby_digital_detail else R.string.settings_dolby_digital_ac3_off),
                checked = uiState.dolbyDigitalOutput,
                onChange = viewModel::setDolbyDigitalOutput,
                modifier = Modifier.settingRow(focusMemory, "dolbyDigitalOutput"),
            )
        }
        item {
            ChoiceSettingRow(
                title = stringResource(R.string.settings_dialogue_boost),
                value = dialogueBoostText(uiState.dialogueBoost),
                options = DialogueBoost.entries,
                isSelected = { it == uiState.dialogueBoost },
                label = { dialogueBoostText(it) },
                onSelect = viewModel::setDialogueBoost,
                panelDescription = stringResource(R.string.settings_dialogue_boost_detail),
                modifier = Modifier.settingRow(focusMemory, "dialogueBoost"),
            )
        }
        item {
            SwitchSettingRow(
                title = stringResource(R.string.settings_night_mode),
                detail = stringResource(R.string.settings_night_mode_detail),
                checked = uiState.nightMode,
                onChange = viewModel::setNightMode,
                modifier = Modifier.settingRow(focusMemory, "nightMode"),
            )
        }
    }
}

private fun passthroughModeText(mode: PassthroughMode): Pair<Int, Int> = when (mode) {
    PassthroughMode.AUTO -> R.string.settings_passthrough_auto to R.string.settings_passthrough_auto_detail
    PassthroughMode.OFF -> R.string.settings_passthrough_off to R.string.settings_passthrough_off_detail
    PassthroughMode.CUSTOM -> R.string.settings_passthrough_custom to R.string.settings_passthrough_custom_detail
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
    languageDisplayName(language, LocalConfiguration.current.locales[0]) ?: stringResource(R.string.settings_language_server)
