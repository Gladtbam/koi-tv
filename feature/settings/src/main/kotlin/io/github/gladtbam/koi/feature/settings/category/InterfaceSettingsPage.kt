package io.github.gladtbam.koi.feature.settings.category

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.gladtbam.koi.core.data.AppLanguage
import io.github.gladtbam.koi.core.data.AppLanguageSetting
import io.github.gladtbam.koi.core.designsystem.theme.KoiThemeSetting
import io.github.gladtbam.koi.core.model.PosterSize
import io.github.gladtbam.koi.core.model.TitleDisplay
import io.github.gladtbam.koi.core.model.UiScale
import io.github.gladtbam.koi.core.ui.FocusMemory
import io.github.gladtbam.koi.feature.settings.R
import io.github.gladtbam.koi.feature.settings.SettingsDestination
import io.github.gladtbam.koi.feature.settings.SettingsViewModel
import kotlinx.coroutines.flow.first

/** “界面”：语言、主题、大小、动画和背景图、首页和侧栏、开机自动打开、打开时接着播放、屏保。 */
@Composable
internal fun InterfaceSettingsPage(
    viewModel: SettingsViewModel,
    focusMemory: FocusMemory,
    onOpen: (SettingsDestination) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val posterSize by viewModel.posterSize.collectAsStateWithLifecycle()
    val titleDisplay by viewModel.titleDisplay.collectAsStateWithLifecycle()
    val uiScale by viewModel.uiScale.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val theme = KoiThemeSetting.get(context)
    // 不放进 ViewModel：Activity 创建时就要同步读到，存在 SharedPreferences 里
    var appLanguage by remember { mutableStateOf(AppLanguageSetting.get(context)) }
    var recreatePending by remember { mutableStateOf(false) }
    if (recreatePending) RecreateWhenFocused()
    SettingsPage(stringResource(R.string.settings_interface), focusMemory, modifier) {
        item {
            OptionSettingRow(
                title = stringResource(R.string.settings_language),
                options = AppLanguage.entries,
                selected = appLanguage,
                text = ::appLanguageText,
                onSelect = { language ->
                    if (AppLanguageSetting.set(context, language)) {
                        appLanguage = language
                        // 重建页面才换成新语言；焦点记忆会回到这一行
                        recreatePending = true
                    }
                },
                modifier = Modifier.settingRow(focusMemory, "language", isDefault = true),
            )
        }
        themeRows(theme, { change -> KoiThemeSetting.update(context, change) }, focusMemory)
        item {
            OptionSettingRow(
                title = stringResource(R.string.settings_ui_scale),
                options = UiScale.entries,
                selected = uiScale,
                text = { uiScaleText(it) to null },
                onSelect = viewModel::setUiScale,
                modifier = Modifier.settingRow(focusMemory, "uiScale"),
                panelDescription = stringResource(R.string.settings_ui_scale_description),
            )
        }
        item {
            LinkSettingRow(
                title = stringResource(R.string.settings_screen_margins),
                detail = stringResource(R.string.settings_screen_margins_detail),
                onClick = { onOpen(SettingsDestination.SCREEN_MARGINS) },
                modifier = Modifier.settingRow(focusMemory, "screenMargins"),
            )
        }
        item {
            OptionSettingRow(
                title = stringResource(R.string.settings_poster_size),
                options = PosterSize.entries,
                selected = posterSize,
                // 每行几张是按标准的界面大小算的
                text = { size ->
                    posterSizeText(size).let { (name, detail) -> name to detail.takeIf { uiScale == UiScale.STANDARD } }
                },
                onSelect = viewModel::setPosterSize,
                modifier = Modifier.settingRow(focusMemory, "posterSize"),
            )
        }
        item {
            OptionSettingRow(
                title = stringResource(R.string.settings_title_display),
                options = TitleDisplay.entries,
                selected = titleDisplay,
                text = { titleDisplayText(it) },
                onSelect = viewModel::setTitleDisplay,
                modifier = Modifier.settingRow(focusMemory, "titleDisplay"),
                panelDescription = stringResource(R.string.settings_title_display_description),
            )
        }
        item {
            SwitchSettingRow(
                title = stringResource(R.string.settings_poster_ratings),
                checked = state.playback.posterRatings,
                onChange = { enabled -> viewModel.updatePlayback { it.copy(posterRatings = enabled) } },
                modifier = Modifier.settingRow(focusMemory, "posterRatings"),
                detail = stringResource(R.string.settings_poster_ratings_detail),
            )
        }
        item {
            SwitchSettingRow(
                title = stringResource(R.string.settings_header_clock),
                checked = state.playback.headerClock,
                onChange = { enabled -> viewModel.updatePlayback { it.copy(headerClock = enabled) } },
                modifier = Modifier.settingRow(focusMemory, "headerClock"),
                detail = stringResource(R.string.settings_header_clock_detail),
            )
        }
        item {
            SwitchSettingRow(
                title = stringResource(R.string.settings_strong_focus),
                checked = state.playback.strongFocus,
                onChange = { enabled -> viewModel.updatePlayback { it.copy(strongFocus = enabled) } },
                modifier = Modifier.settingRow(focusMemory, "strongFocus"),
                detail = stringResource(R.string.settings_strong_focus_detail),
            )
        }
        item {
            KeySoundsRow(
                checked = state.playback.keySounds,
                onChange = { enabled -> viewModel.updatePlayback { it.copy(keySounds = enabled) } },
                modifier = Modifier.settingRow(focusMemory, "keySounds"),
            )
        }
        item {
            SwitchSettingRow(
                title = stringResource(R.string.settings_simple_interface),
                checked = state.playback.simpleInterface,
                onChange = { enabled -> viewModel.updatePlayback { it.copy(simpleInterface = enabled) } },
                modifier = Modifier.settingRow(focusMemory, "simpleInterface"),
                detail = stringResource(R.string.settings_simple_interface_detail),
            )
        }
        item {
            SwitchSettingRow(
                title = stringResource(R.string.settings_animations),
                checked = state.playback.animations,
                onChange = { enabled -> viewModel.updatePlayback { it.copy(animations = enabled) } },
                modifier = Modifier.settingRow(focusMemory, "animations"),
                detail = stringResource(R.string.settings_animations_detail),
            )
        }
        item {
            SwitchSettingRow(
                title = stringResource(R.string.settings_backdrop),
                checked = state.playback.backdropFollowsFocus,
                onChange = { enabled -> viewModel.updatePlayback { it.copy(backdropFollowsFocus = enabled) } },
                modifier = Modifier.settingRow(focusMemory, "backdrop"),
                detail = stringResource(R.string.settings_backdrop_detail),
            )
        }
        item {
            SwitchSettingRow(
                title = stringResource(R.string.settings_poster_colors),
                checked = state.playback.posterColors,
                onChange = { enabled -> viewModel.updatePlayback { it.copy(posterColors = enabled) } },
                modifier = Modifier.settingRow(focusMemory, "posterColors"),
                detail = stringResource(R.string.settings_poster_colors_detail),
            )
        }
        item {
            SwitchSettingRow(
                title = stringResource(R.string.settings_missing_episodes),
                checked = state.playback.showMissingEpisodes,
                onChange = { shown -> viewModel.updatePlayback { it.copy(showMissingEpisodes = shown) } },
                modifier = Modifier.settingRow(focusMemory, "missingEpisodes"),
                detail = stringResource(R.string.settings_missing_episodes_detail),
            )
        }
        item {
            LinkSettingRow(
                title = stringResource(R.string.settings_home_layout),
                detail = stringResource(R.string.settings_home_layout_detail),
                onClick = { onOpen(SettingsDestination.HOME_LAYOUT) },
                modifier = Modifier.settingRow(focusMemory, "homeLayout"),
            )
        }
        item { StartOnBootRow(Modifier.settingRow(focusMemory, "startOnBoot")) }
        item {
            SwitchSettingRow(
                title = stringResource(R.string.settings_resume_on_open),
                checked = state.playback.resumeOnOpen,
                onChange = { enabled -> viewModel.updatePlayback { it.copy(resumeOnOpen = enabled) } },
                modifier = Modifier.settingRow(focusMemory, "resumeOnOpen"),
                detail = stringResource(R.string.settings_resume_on_open_detail),
            )
        }
        item {
            // 系统屏保要在电视自己的设置里选，这里说明在哪选
            LinkSettingRow(
                title = stringResource(R.string.settings_screensaver),
                detail = stringResource(R.string.settings_screensaver_detail),
                onClick = { onOpen(SettingsDestination.SCREENSAVER) },
                modifier = Modifier.settingRow(focusMemory, "screensaver"),
            )
        }
    }
}

/**
 * 等语言面板关掉、页面重新拿到窗口焦点再重建 Activity。面板的窗口还没关时重建，新页面拿不到按键，
 * 下一次按键会让系统判定应用无响应。
 */
@Composable
private fun RecreateWhenFocused() {
    val context = LocalContext.current
    val windowInfo = LocalWindowInfo.current
    LaunchedEffect(Unit) {
        snapshotFlow { windowInfo.isWindowFocused }.first { it }
        context.findActivity()?.recreate()
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun appLanguageText(language: AppLanguage): Pair<Int, Int?> = when (language) {
    AppLanguage.SYSTEM -> R.string.settings_language_system to R.string.settings_language_system_detail
    AppLanguage.ENGLISH -> R.string.settings_language_english to null
    AppLanguage.SIMPLIFIED_CHINESE -> R.string.settings_language_simplified_chinese to null
    AppLanguage.TRADITIONAL_CHINESE -> R.string.settings_language_traditional_chinese to null
}

private fun uiScaleText(scale: UiScale): Int = when (scale) {
    UiScale.SMALL -> R.string.settings_ui_scale_small
    UiScale.STANDARD -> R.string.settings_ui_scale_standard
    UiScale.LARGE -> R.string.settings_ui_scale_large
    UiScale.EXTRA_LARGE -> R.string.settings_ui_scale_extra_large
}

private fun titleDisplayText(display: TitleDisplay): Pair<Int, Int?> = when (display) {
    TitleDisplay.TRANSLATED ->
        R.string.settings_title_display_translated to
            R.string.settings_title_display_translated_detail
    TitleDisplay.ORIGINAL -> R.string.settings_title_display_original to R.string.settings_title_display_original_detail
    TitleDisplay.BOTH -> R.string.settings_title_display_both to R.string.settings_title_display_both_detail
}

/** 名称和每行大约几张海报，张数见媒体库页的 gridCellMinWidth。 */
private fun posterSizeText(size: PosterSize): Pair<Int, Int> = when (size) {
    PosterSize.SMALL -> R.string.settings_poster_size_small to R.string.settings_poster_size_small_detail
    PosterSize.MEDIUM -> R.string.settings_poster_size_medium to R.string.settings_poster_size_medium_detail
    PosterSize.LARGE -> R.string.settings_poster_size_large to R.string.settings_poster_size_large_detail
}
