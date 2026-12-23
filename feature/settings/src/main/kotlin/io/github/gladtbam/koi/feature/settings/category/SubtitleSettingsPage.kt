package io.github.gladtbam.koi.feature.settings.category

import android.text.format.Formatter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.ListItem
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.data.LanguagePreference
import io.github.gladtbam.koi.core.data.subtitles.LocalSubtitleUsage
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
    val localSubtitles by viewModel.localSubtitleUsage.collectAsStateWithLifecycle()
    var clearedLocalSubtitles by remember { mutableStateOf(false) }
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
        // 没有传过字幕时不列出。刚清除时保留这一行，焦点不会跳走
        localSubtitles?.takeIf { it.count > 0 || clearedLocalSubtitles }?.let { usage ->
            item {
                LocalSubtitlesRow(
                    usage = usage,
                    onClear = {
                        clearedLocalSubtitles = true
                        viewModel.clearLocalSubtitles()
                    },
                    modifier = Modifier.settingRow(focusMemory, "localSubtitles"),
                )
            }
        }
    }
}

/** 从手机传来的字幕占了多少空间，按两次确认键全部删除。 */
@Composable
private fun LocalSubtitlesRow(usage: LocalSubtitleUsage, onClear: () -> Unit, modifier: Modifier = Modifier) {
    var confirming by remember { mutableStateOf(false) }
    ListItem(
        selected = false,
        onClick = {
            if (confirming) onClear()
            confirming = !confirming && usage.count > 0
        },
        modifier = modifier.onFocusChanged { if (!it.hasFocus) confirming = false },
        headlineContent = { Text(stringResource(R.string.settings_local_subtitles)) },
        supportingContent = {
            Text(
                when {
                    usage.count == 0 -> stringResource(R.string.settings_local_subtitles_empty)
                    confirming -> stringResource(R.string.settings_local_subtitles_confirm)
                    else -> pluralStringResource(
                        R.plurals.settings_local_subtitles_usage,
                        usage.count,
                        usage.count,
                        Formatter.formatShortFileSize(LocalContext.current, usage.bytes),
                    )
                },
            )
        },
    )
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
