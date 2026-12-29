package io.github.gladtbam.koi.feature.settings.screensaver

import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.gladtbam.koi.core.data.ScreensaverSettings
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.ui.ChoiceSettingRow
import io.github.gladtbam.koi.core.ui.RestoreFocusEffect
import io.github.gladtbam.koi.core.ui.rememberFocusMemory
import io.github.gladtbam.koi.core.ui.restorableFocus
import io.github.gladtbam.koi.feature.settings.R
import io.github.gladtbam.koi.feature.settings.SectionTitle
import io.github.gladtbam.koi.feature.settings.SettingsListPage
import io.github.gladtbam.koi.feature.settings.category.LinkSettingRow
import io.github.gladtbam.koi.feature.settings.category.SwitchSettingRow

/** 设置里的“屏保”：预览，多久换一张，显示什么，用哪些媒体库的图。 */
@Composable
fun ScreensaverSettingsScreen(
    onPreview: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ScreensaverSettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    ScreensaverSettingsContent(state, onPreview, viewModel::update, viewModel::setLibraryUsed, modifier)
}

@Composable
internal fun ScreensaverSettingsContent(
    state: ScreensaverSettingsUiState,
    onPreview: () -> Unit,
    onChange: ((ScreensaverSettings) -> ScreensaverSettings) -> Unit,
    onLibraryUsedChange: (id: String, used: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val focusMemory = rememberFocusMemory()
    RestoreFocusEffect(focusMemory, Unit)
    SettingsListPage(
        title = stringResource(R.string.settings_screensaver),
        intro = stringResource(R.string.settings_screensaver_detail),
        focusMemory = focusMemory,
        modifier = modifier,
    ) {
        item(key = "preview") {
            LinkSettingRow(
                title = stringResource(R.string.screensaver_settings_preview),
                detail = stringResource(R.string.screensaver_settings_preview_detail),
                onClick = onPreview,
                modifier = Modifier.restorableFocus(focusMemory, key = "preview", isDefault = true),
            )
        }
        item(key = "interval") {
            ChoiceSettingRow(
                title = stringResource(R.string.screensaver_settings_interval),
                value = intervalText(state.settings.slideSeconds),
                options = ScreensaverSettings.SLIDE_SECONDS,
                isSelected = { it == state.settings.slideSeconds },
                label = { intervalText(it) },
                onSelect = { seconds -> onChange { it.copy(slideSeconds = seconds) } },
                modifier = Modifier.restorableFocus(focusMemory, key = "interval"),
            )
        }
        item(key = "title") {
            SwitchSettingRow(
                title = stringResource(R.string.screensaver_settings_title),
                checked = state.settings.showTitle,
                onChange = { shown -> onChange { it.copy(showTitle = shown) } },
                modifier = Modifier.restorableFocus(focusMemory, key = "title"),
                detail = stringResource(R.string.screensaver_settings_title_detail),
            )
        }
        item(key = "clock") {
            SwitchSettingRow(
                title = stringResource(R.string.screensaver_settings_clock),
                checked = state.settings.showClock,
                onChange = { shown -> onChange { it.copy(showClock = shown) } },
                modifier = Modifier.restorableFocus(focusMemory, key = "clock"),
                detail = stringResource(R.string.screensaver_settings_clock_detail),
            )
        }
        val libraries = state.libraries.orEmpty()
        if (libraries.isNotEmpty()) {
            item(key = "libraries") { SectionTitle(stringResource(R.string.screensaver_settings_libraries)) }
            items(libraries, key = { "library/" + it.id }) { library ->
                SwitchSettingRow(
                    title = library.name,
                    checked = library.used,
                    onChange = { onLibraryUsedChange(library.id, it) },
                    modifier = Modifier.restorableFocus(focusMemory, key = "library/" + library.id),
                )
            }
        }
    }
}

@Composable
private fun intervalText(seconds: Int): String = if (seconds % 60 == 0) {
    pluralStringResource(R.plurals.screensaver_settings_minutes, seconds / 60, seconds / 60)
} else {
    pluralStringResource(R.plurals.screensaver_settings_seconds, seconds, seconds)
}

@Preview(device = "id:tv_1080p")
@Composable
private fun ScreensaverSettingsPreview() {
    KoiTheme {
        ScreensaverSettingsContent(
            state = ScreensaverSettingsUiState(
                libraries = listOf(
                    ScreensaverLibrary("1", "动画", used = true),
                    ScreensaverLibrary("2", "电影", used = false),
                ),
            ),
            onPreview = {},
            onChange = {},
            onLibraryUsedChange = { _, _ -> },
        )
    }
}
