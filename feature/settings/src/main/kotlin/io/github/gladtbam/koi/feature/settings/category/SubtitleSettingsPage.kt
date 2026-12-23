package io.github.gladtbam.koi.feature.settings.category

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.gladtbam.koi.core.data.LanguagePreference
import io.github.gladtbam.koi.core.model.SecondarySubtitlePosition
import io.github.gladtbam.koi.core.ui.ChoiceSettingRow
import io.github.gladtbam.koi.core.ui.rememberFocusMemory
import io.github.gladtbam.koi.feature.settings.R
import io.github.gladtbam.koi.feature.settings.SettingsDestination
import io.github.gladtbam.koi.feature.settings.SettingsViewModel
import io.github.gladtbam.koi.feature.settings.subtitles.textSubtitleStyleSummary

/** “字幕”：字幕语言、样式和字体。 */
@Composable
internal fun SubtitleSettingsPage(viewModel: SettingsViewModel, onOpen: (SettingsDestination) -> Unit, modifier: Modifier = Modifier) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val languages = uiState.languages
    val focusMemory = rememberFocusMemory()
    SettingsPage(stringResource(R.string.settings_subtitles), focusMemory, modifier) {
        item {
            ChoiceSettingRow(
                title = stringResource(R.string.settings_subtitle_language),
                value = subtitleLanguageText(languages.subtitle),
                options = listOf(null, LanguagePreference.SUBTITLES_OFF) + LanguagePreference.SUBTITLE_LANGUAGES,
                isSelected = { it == languages.subtitle },
                label = { subtitleLanguageText(it) },
                onSelect = { viewModel.setLanguages(languages.copy(subtitle = it)) },
                panelDescription = stringResource(R.string.settings_subtitle_language_detail),
                modifier = Modifier.settingRow(focusMemory, "subtitleLanguage", isDefault = true),
            )
        }
        // 选了具体语言才用得上
        if (languages.subtitle != null && languages.subtitle != LanguagePreference.SUBTITLES_OFF) {
            item {
                SwitchSettingRow(
                    title = stringResource(R.string.settings_hide_other_subtitles),
                    detail = stringResource(R.string.settings_hide_other_subtitles_detail),
                    checked = languages.hideOtherSubtitles,
                    onChange = { viewModel.setLanguages(languages.copy(hideOtherSubtitles = it)) },
                    modifier = Modifier.settingRow(focusMemory, "hideOtherSubtitles"),
                )
            }
        }
        item {
            SwitchSettingRow(
                title = stringResource(R.string.settings_subtitles_in_black_bar),
                detail = stringResource(R.string.settings_subtitles_in_black_bar_detail),
                checked = uiState.subtitlesInBlackBar,
                onChange = viewModel::setSubtitlesInBlackBar,
                modifier = Modifier.settingRow(focusMemory, "subtitlesInBlackBar"),
            )
        }
        item {
            OptionSettingRow(
                title = stringResource(R.string.settings_secondary_subtitle_position),
                options = SecondarySubtitlePosition.entries,
                selected = uiState.secondarySubtitlePosition,
                text = ::secondaryPositionText,
                onSelect = viewModel::setSecondarySubtitlePosition,
                panelDescription = stringResource(R.string.settings_secondary_subtitle_position_detail),
                modifier = Modifier.settingRow(focusMemory, "secondarySubtitlePosition"),
            )
        }
        item {
            LinkSettingRow(
                title = stringResource(R.string.settings_text_subtitle_style),
                detail = textSubtitleStyleSummary(uiState.textSubtitleStyle),
                onClick = { onOpen(SettingsDestination.TEXT_SUBTITLE_STYLE) },
                modifier = Modifier.settingRow(focusMemory, "textSubtitleStyle"),
            )
        }
        item {
            LinkSettingRow(
                title = stringResource(R.string.settings_fonts),
                detail = stringResource(R.string.settings_fonts_detail),
                onClick = { onOpen(SettingsDestination.FONTS) },
                modifier = Modifier.settingRow(focusMemory, "fonts"),
            )
        }
    }
}

@Composable
private fun subtitleLanguageText(language: String?): String =
    if (language == LanguagePreference.SUBTITLES_OFF) stringResource(R.string.settings_subtitle_language_off) else preferredLanguageText(language)

private fun secondaryPositionText(position: SecondarySubtitlePosition): Pair<Int, Int> = when (position) {
    SecondarySubtitlePosition.AVOID -> R.string.secondary_position_avoid to R.string.secondary_position_avoid_detail
    SecondarySubtitlePosition.ABOVE -> R.string.secondary_position_above to R.string.secondary_position_above_detail
    SecondarySubtitlePosition.BELOW -> R.string.secondary_position_below to R.string.secondary_position_below_detail
    SecondarySubtitlePosition.TOP -> R.string.secondary_position_top to R.string.secondary_position_top_detail
}
