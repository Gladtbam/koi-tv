package io.github.gladtbam.koi.feature.settings.category

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.gladtbam.koi.core.data.LanguagePreference
import io.github.gladtbam.koi.core.data.SubtitleKeywords
import io.github.gladtbam.koi.core.model.PhoneField
import io.github.gladtbam.koi.core.model.SecondarySubtitlePosition
import io.github.gladtbam.koi.core.model.SubtitleResolution
import io.github.gladtbam.koi.core.ui.ChoiceSettingRow
import io.github.gladtbam.koi.core.ui.FocusMemory
import io.github.gladtbam.koi.core.ui.MultiChoicePanel
import io.github.gladtbam.koi.feature.settings.R
import io.github.gladtbam.koi.feature.settings.SettingsDestination
import io.github.gladtbam.koi.feature.settings.SettingsViewModel
import io.github.gladtbam.koi.feature.settings.TextDialog
import io.github.gladtbam.koi.feature.settings.subtitles.textSubtitleStyleSummary

/** “字幕”：字幕语言、样式和字体。 */
@Composable
internal fun SubtitleSettingsPage(
    viewModel: SettingsViewModel,
    focusMemory: FocusMemory,
    onOpen: (SettingsDestination) -> Unit,
    modifier: Modifier = Modifier,
    device: DeviceOptionsViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val languages = uiState.playback.languages
    SettingsPage(stringResource(R.string.settings_subtitles), focusMemory, modifier) {
        item {
            ChoiceSettingRow(
                title = stringResource(R.string.settings_subtitle_language),
                value = subtitleLanguageText(languages.subtitle),
                options = listOf(null, LanguagePreference.SUBTITLES_OFF) + LanguagePreference.SUBTITLE_LANGUAGES,
                isSelected = { it == languages.subtitle },
                label = { subtitleLanguageText(it) },
                onSelect = { value ->
                    viewModel.updatePlayback { it.copy(languages = it.languages.copy(subtitle = value)) }
                },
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
                    onChange = { value ->
                        viewModel.updatePlayback { it.copy(languages = it.languages.copy(hideOtherSubtitles = value)) }
                    },
                    modifier = Modifier.settingRow(focusMemory, "hideOtherSubtitles"),
                )
            }
        }
        // 不显示字幕时，强制字幕也不显示
        if (languages.subtitle != LanguagePreference.SUBTITLES_OFF) {
            item {
                UnderstoodLanguagesRow(
                    languages = languages,
                    onSelect = { language, selected ->
                        viewModel.updatePlayback {
                            it.copy(languages = it.languages.withUnderstood(language, selected))
                        }
                    },
                    modifier = Modifier.settingRow(focusMemory, "understoodLanguages"),
                )
            }
        }
        if (languages.subtitle != LanguagePreference.SUBTITLES_OFF) {
            item {
                SubtitleKeywordsRow(
                    words = uiState.playback.subtitleKeywords,
                    onChange = { words -> viewModel.updatePlayback { it.copy(subtitleKeywords = words) } },
                    modifier = Modifier.settingRow(focusMemory, "subtitleKeywords"),
                )
            }
        }
        item {
            SwitchSettingRow(
                title = stringResource(R.string.settings_subtitles_in_black_bar),
                detail = stringResource(R.string.settings_subtitles_in_black_bar_detail),
                checked = uiState.playback.subtitlesInBlackBar,
                onChange = { enabled -> viewModel.updatePlayback { it.copy(subtitlesInBlackBar = enabled) } },
                modifier = Modifier.settingRow(focusMemory, "subtitlesInBlackBar"),
            )
        }
        item {
            SwitchSettingRow(
                title = stringResource(R.string.settings_align_subtitles),
                detail = stringResource(R.string.settings_align_subtitles_detail),
                checked = uiState.playback.alignSubtitles,
                onChange = { enabled -> viewModel.updatePlayback { it.copy(alignSubtitles = enabled) } },
                modifier = Modifier.settingRow(focusMemory, "alignSubtitles"),
            )
        }
        item {
            OptionSettingRow(
                title = stringResource(R.string.settings_secondary_subtitle_position),
                options = SecondarySubtitlePosition.entries,
                selected = uiState.playback.secondarySubtitlePosition,
                text = ::secondaryPositionText,
                onSelect = { position -> viewModel.updatePlayback { it.copy(secondarySubtitlePosition = position) } },
                panelDescription = stringResource(R.string.settings_secondary_subtitle_position_detail),
                modifier = Modifier.settingRow(focusMemory, "secondarySubtitlePosition"),
            )
        }
        item {
            val selected = uiState.playback.subtitleResolution.takeIf {
                it in device.subtitleResolutions
            } ?: SubtitleResolution.AUTO
            ChoiceSettingRow(
                title = stringResource(R.string.settings_subtitle_resolution),
                value = subtitleResolutionText(selected),
                options = device.subtitleResolutions,
                isSelected = { it == selected },
                label = { subtitleResolutionText(it) },
                optionDetail = {
                    when (it) {
                        SubtitleResolution.AUTO ->
                            stringResource(
                                R.string.settings_subtitle_resolution_auto_detail,
                                subtitleResolutionText(device.autoSubtitleResolution),
                            )
                        SubtitleResolution.P2160 -> stringResource(R.string.settings_subtitle_resolution_4k_detail)
                        else -> null
                    }
                },
                onSelect = { value -> viewModel.updatePlayback { it.copy(subtitleResolution = value) } },
                panelDescription = stringResource(R.string.settings_subtitle_resolution_detail),
                modifier = Modifier.settingRow(focusMemory, "subtitleResolution"),
            )
        }
        item {
            LinkSettingRow(
                title = stringResource(R.string.settings_text_subtitle_style),
                detail = textSubtitleStyleSummary(uiState.playback.textSubtitleStyle),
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

/** 听得懂的语言：一行写着选了哪些，按下从右侧选。名字可能很长，放在标题下面。 */
@Composable
private fun UnderstoodLanguagesRow(
    languages: LanguagePreference,
    onSelect: (language: String, selected: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    var open by remember { mutableStateOf(false) }
    val title = stringResource(R.string.settings_understood_languages)
    val selected =
        LanguagePreference.AUDIO_LANGUAGES.filter { it in languages.understood }.map { preferredLanguageText(it) }
    LinkSettingRow(
        title = title,
        detail = selected.joinToString(stringResource(R.string.settings_languages_separator))
            .ifEmpty { stringResource(R.string.settings_understood_languages_none) },
        onClick = { open = true },
        modifier = modifier,
    )
    if (open) {
        MultiChoicePanel(
            title = title,
            options = LanguagePreference.AUDIO_LANGUAGES,
            isSelected = { it in languages.understood },
            label = { preferredLanguageText(it) },
            onSelect = onSelect,
            onDismiss = { open = false },
            description = stringResource(R.string.settings_understood_languages_detail),
        )
    }
}

/** 字幕关键词：一行写着填了哪些，没填时写用法，按下输入。 */
@Composable
private fun SubtitleKeywordsRow(words: List<String>, onChange: (List<String>) -> Unit, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    val title = stringResource(R.string.settings_subtitle_keywords)
    val text = words.joinToString(stringResource(R.string.settings_languages_separator))
    LinkSettingRow(
        title = title,
        detail = text.ifEmpty { stringResource(R.string.settings_subtitle_keywords_detail) },
        onClick = { open = true },
        modifier = modifier,
    )
    if (open) {
        TextDialog(
            title = title,
            label = stringResource(R.string.settings_subtitle_keywords_label),
            text = text,
            placeholder = stringResource(R.string.settings_subtitle_keywords_placeholder),
            description = stringResource(R.string.settings_subtitle_keywords_hint),
            phoneField = PhoneField.KEYWORDS,
            onSave = {
                onChange(SubtitleKeywords.parse(it))
                open = false
            },
            onDismiss = { open = false },
        )
    }
}

@Composable
private fun subtitleLanguageText(language: String?): String = if (language == LanguagePreference.SUBTITLES_OFF) {
    stringResource(R.string.settings_subtitle_language_off)
} else {
    preferredLanguageText(language)
}

@Composable
private fun subtitleResolutionText(resolution: SubtitleResolution): String = when (resolution) {
    SubtitleResolution.AUTO -> stringResource(R.string.settings_subtitle_resolution_auto)
    SubtitleResolution.P720 -> "720p"
    SubtitleResolution.P1080 -> "1080p"
    SubtitleResolution.P2160 -> "4K"
}

private fun secondaryPositionText(position: SecondarySubtitlePosition): Pair<Int, Int> = when (position) {
    SecondarySubtitlePosition.AVOID -> R.string.secondary_position_avoid to R.string.secondary_position_avoid_detail
    SecondarySubtitlePosition.ABOVE -> R.string.secondary_position_above to R.string.secondary_position_above_detail
    SecondarySubtitlePosition.BELOW -> R.string.secondary_position_below to R.string.secondary_position_below_detail
    SecondarySubtitlePosition.TOP -> R.string.secondary_position_top to R.string.secondary_position_top_detail
}
