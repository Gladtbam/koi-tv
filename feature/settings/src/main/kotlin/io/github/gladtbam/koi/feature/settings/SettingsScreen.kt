package io.github.gladtbam.koi.feature.settings

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.text.format.Formatter
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Button
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Switch
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.data.AppLanguage
import io.github.gladtbam.koi.core.data.AppLanguageSetting
import io.github.gladtbam.koi.core.data.LanguagePreference
import io.github.gladtbam.koi.core.data.subtitles.LocalSubtitleUsage
import io.github.gladtbam.koi.core.data.update.AvailableUpdate
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.designsystem.theme.KoiThemeSetting
import io.github.gladtbam.koi.core.designsystem.theme.KoiThemeStyle
import io.github.gladtbam.koi.core.designsystem.theme.savedKoiThemeStyle
import io.github.gladtbam.koi.core.icons.KoiIcon
import io.github.gladtbam.koi.core.icons.KoiIcons
import io.github.gladtbam.koi.core.model.AudioPassthrough
import io.github.gladtbam.koi.core.model.DialogueBoost
import io.github.gladtbam.koi.core.model.HdrVideoMode
import io.github.gladtbam.koi.core.model.PassthroughFormat
import io.github.gladtbam.koi.core.model.PassthroughMode
import io.github.gladtbam.koi.core.model.PosterSize
import io.github.gladtbam.koi.core.model.SecondarySubtitlePosition
import io.github.gladtbam.koi.core.model.SeekSeconds
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.SkipMode
import io.github.gladtbam.koi.core.model.SkipPreferences
import io.github.gladtbam.koi.core.model.StreamQuality
import io.github.gladtbam.koi.core.model.UiScale
import io.github.gladtbam.koi.core.ui.ChoiceSettingRow
import io.github.gladtbam.koi.core.ui.EnterPinDialog
import io.github.gladtbam.koi.core.ui.FocusMemory
import io.github.gladtbam.koi.core.ui.RestoreFocusEffect
import io.github.gladtbam.koi.core.ui.dialogueBoostText
import io.github.gladtbam.koi.core.ui.focusMemoryContainer
import io.github.gladtbam.koi.core.ui.languageDisplayName
import io.github.gladtbam.koi.core.ui.rememberAppVersionText
import io.github.gladtbam.koi.core.ui.rememberFocusMemory
import io.github.gladtbam.koi.core.ui.restorableFocus
import io.github.gladtbam.koi.core.ui.streamQualityText
import io.github.gladtbam.koi.core.ui.tryRequestFocus
import io.github.gladtbam.koi.feature.settings.legal.LegalDocument
import io.github.gladtbam.koi.feature.settings.subtitles.textSubtitleStyleSummary
import io.github.gladtbam.koi.feature.settings.update.SettingsUpdateDialog
import io.github.gladtbam.koi.feature.settings.update.UpdateActions
import io.github.gladtbam.koi.feature.settings.update.UpdateCheckRequest
import io.github.gladtbam.koi.feature.settings.update.UpdateSettingsState
import io.github.gladtbam.koi.feature.settings.update.updateItems
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

/** 一栏内容的最大宽度：电视上整行拉满太宽，眼睛要从左扫到右。 */
internal val ContentMaxWidth = 720.dp

@Composable
fun SettingsScreen(
    onAddAccount: () -> Unit,
    onOpenTextSubtitleStyle: () -> Unit,
    onOpenFonts: () -> Unit,
    onOpenRemoteKeys: () -> Unit,
    onOpenHomeLayout: () -> Unit,
    onOpenServerAddresses: () -> Unit,
    onOpenTransfer: () -> Unit,
    onPreviewScreensaver: () -> Unit,
    onOpenDevice: () -> Unit,
    onOpenLicenses: () -> Unit,
    onOpenLegalDocument: (LegalDocument) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val posterSize by viewModel.posterSize.collectAsStateWithLifecycle()
    val uiScale by viewModel.uiScale.collectAsStateWithLifecycle()
    val localSubtitles by viewModel.localSubtitleUsage.collectAsStateWithLifecycle()
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()
    val updateActions = remember(viewModel) {
        UpdateActions(
            onCheck = viewModel::checkForUpdates,
            onAutoCheckChange = viewModel::setAutoCheckUpdates,
            onTestChannelChange = viewModel::setTestUpdates,
            onUpdate = viewModel::startUpdate,
            onCancel = viewModel::cancelUpdate,
            onReinstall = viewModel::reinstallUpdate,
            onSkip = viewModel::skipUpdate,
        )
    }
    val accountLockActions = remember(viewModel) {
        AccountLockActions(
            onUnlock = viewModel::unlock,
            onSetPin = viewModel::setPin,
            onClearPin = viewModel::clearPin,
            onAskOnStartChange = viewModel::setAskAccountOnStart,
        )
    }
    val context = LocalContext.current
    // 不放进 ViewModel：Activity 创建时就要同步读到，存在 SharedPreferences 里
    var appLanguage by remember { mutableStateOf(AppLanguageSetting.get(context)) }
    var recreatePending by remember { mutableStateOf(false) }
    if (recreatePending) {
        val windowInfo = LocalWindowInfo.current
        LaunchedEffect(Unit) {
            // 等语言面板关掉、页面重新拿到窗口焦点再重建。面板的窗口还没关时重建，新页面拿不到按键，
            // 下一次按键会让系统判定应用无响应
            snapshotFlow { windowInfo.isWindowFocused }.first { it }
            context.findActivity()?.recreate()
        }
    }
    SettingsContent(
        uiState = uiState,
        appVersion = rememberAppVersionText(),
        appLanguage = appLanguage,
        themeStyle = savedKoiThemeStyle(),
        onThemeStyleChange = { KoiThemeSetting.set(context, it) },
        posterSize = posterSize,
        onPosterSizeChange = viewModel::setPosterSize,
        uiScale = uiScale,
        onUiScaleChange = viewModel::setUiScale,
        onAppLanguageChange = { language ->
            if (AppLanguageSetting.set(context, language)) {
                appLanguage = language
                // 重建页面才换成新语言；焦点记忆会回到这一行
                recreatePending = true
            }
        },
        onSwitchAccount = viewModel::switchTo,
        onAddAccount = onAddAccount,
        onSignOut = viewModel::signOut,
        onAutoFrameRateChange = viewModel::setAutoFrameRate,
        onMatchResolutionChange = viewModel::setMatchResolution,
        onAutoPlayNextChange = viewModel::setAutoPlayNext,
        onPauseInfoChange = viewModel::setPauseInfo,
        onNightModeChange = viewModel::setNightMode,
        onAudioPassthroughChange = viewModel::updateAudioPassthrough,
        onDolbyDigitalOutputChange = viewModel::setDolbyDigitalOutput,
        onDialogueBoostChange = viewModel::setDialogueBoost,
        onSkipPreferencesChange = viewModel::updateSkipPreferences,
        onSeekSecondsChange = viewModel::updateSeekSeconds,
        onResumeRewindChange = viewModel::setResumeRewind,
        onLanguagesChange = viewModel::setLanguages,
        onLowerQualityOnSlowNetworkChange = viewModel::setLowerQualityOnSlowNetwork,
        onDefaultQualityChange = viewModel::setDefaultQuality,
        onSecondarySubtitlePositionChange = viewModel::setSecondarySubtitlePosition,
        onClearDecodeRecords = viewModel::clearDecodeRecords,
        localSubtitles = localSubtitles,
        onClearLocalSubtitles = viewModel::clearLocalSubtitles,
        onHdrVideoChange = viewModel::setHdrVideo,
        onErrorReportsChange = viewModel::setErrorReports,
        onOpenTextSubtitleStyle = onOpenTextSubtitleStyle,
        onOpenFonts = onOpenFonts,
        onOpenRemoteKeys = onOpenRemoteKeys,
        onOpenHomeLayout = onOpenHomeLayout,
        onOpenServerAddresses = onOpenServerAddresses,
        onOpenTransfer = onOpenTransfer,
        onPreviewScreensaver = onPreviewScreensaver,
        onOpenDevice = onOpenDevice,
        onOpenLicenses = onOpenLicenses,
        onOpenLegalDocument = onOpenLegalDocument,
        update = updateState,
        updateActions = updateActions,
        accountLockActions = accountLockActions,
        modifier = modifier,
    )
}

@Composable
internal fun SettingsContent(
    uiState: SettingsUiState,
    appVersion: String,
    appLanguage: AppLanguage,
    themeStyle: KoiThemeStyle,
    onThemeStyleChange: (KoiThemeStyle) -> Unit,
    posterSize: PosterSize,
    onPosterSizeChange: (PosterSize) -> Unit,
    uiScale: UiScale,
    onUiScaleChange: (UiScale) -> Unit,
    onAppLanguageChange: (AppLanguage) -> Unit,
    onSwitchAccount: (String) -> Unit,
    onAddAccount: () -> Unit,
    onSignOut: () -> Unit,
    onAutoFrameRateChange: (Boolean) -> Unit,
    onMatchResolutionChange: (Boolean) -> Unit,
    onAutoPlayNextChange: (Boolean) -> Unit,
    onPauseInfoChange: (Boolean) -> Unit,
    onNightModeChange: (Boolean) -> Unit,
    onAudioPassthroughChange: ((AudioPassthrough) -> AudioPassthrough) -> Unit,
    onDolbyDigitalOutputChange: (Boolean) -> Unit,
    onDialogueBoostChange: (DialogueBoost) -> Unit,
    onSkipPreferencesChange: ((SkipPreferences) -> SkipPreferences) -> Unit,
    onSeekSecondsChange: ((SeekSeconds) -> SeekSeconds) -> Unit,
    onResumeRewindChange: (Int) -> Unit,
    onLanguagesChange: (LanguagePreference) -> Unit,
    onLowerQualityOnSlowNetworkChange: (Boolean) -> Unit,
    onDefaultQualityChange: (StreamQuality) -> Unit,
    onSecondarySubtitlePositionChange: (SecondarySubtitlePosition) -> Unit,
    onClearDecodeRecords: () -> Unit,
    localSubtitles: LocalSubtitleUsage?,
    onClearLocalSubtitles: () -> Unit,
    onHdrVideoChange: (HdrVideoMode) -> Unit,
    onErrorReportsChange: (Boolean) -> Unit,
    onOpenTextSubtitleStyle: () -> Unit,
    onOpenFonts: () -> Unit,
    onOpenRemoteKeys: () -> Unit,
    onOpenHomeLayout: () -> Unit,
    onOpenServerAddresses: () -> Unit,
    onOpenTransfer: () -> Unit,
    onPreviewScreensaver: () -> Unit,
    onOpenDevice: () -> Unit,
    onOpenLicenses: () -> Unit,
    onOpenLegalDocument: (LegalDocument) -> Unit,
    modifier: Modifier = Modifier,
    update: UpdateSettingsState = UpdateSettingsState(),
    updateActions: UpdateActions = UpdateActions(),
    accountLockActions: AccountLockActions = AccountLockActions(),
) {
    // 第一次进来焦点在当前账号上；从添加账号返回时回到原来的按钮
    val focusMemory = rememberFocusMemory()
    var clearedLocalSubtitles by remember { mutableStateOf(false) }
    var updateDialog by remember { mutableStateOf<AvailableUpdate?>(null) }
    var unlocking by remember { mutableStateOf<AccountItem?>(null) }
    var updateCheck by remember { mutableStateOf(UpdateCheckRequest.NONE) }
    RestoreFocusEffect(focusMemory, uiState.activeAccount?.key)
    // 换了主题时整页重新挂到新的主题下，焦点会丢：放回“主题”这一行，主题只能从这里换
    val themeRowFocus = remember { FocusRequester() }
    var shownTheme by remember { mutableStateOf(themeStyle) }
    LaunchedEffect(themeStyle) {
        if (themeStyle == shownTheme) return@LaunchedEffect
        shownTheme = themeStyle
        withFrameNanos { }
        themeRowFocus.tryRequestFocus()
    }

    Surface(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            // 从左侧导航回来时回到原来的控件
            modifier = Modifier
                .focusMemoryContainer(focusMemory)
                .focusRestorer(),
            contentPadding = PaddingValues(horizontal = KoiDimens.SafeAreaHorizontal, vertical = KoiDimens.SafeAreaVertical),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Text(text = stringResource(R.string.settings_title), style = MaterialTheme.typography.headlineMedium)
            }
            item { SectionTitle(stringResource(R.string.settings_accounts)) }
            items(uiState.accounts, key = { it.key }) { account ->
                AccountRow(
                    account = account,
                    onClick = {
                        when {
                            account.isActive -> Unit
                            account.locked -> unlocking = account
                            else -> onSwitchAccount(account.key)
                        }
                    },
                    modifier = Modifier.restorableFocus(focusMemory, key = account.key, isDefault = account.isActive),
                )
            }
            item {
                AccountActions(
                    focusMemory = focusMemory,
                    signingOut = uiState.signingOut,
                    canSignOut = uiState.activeAccount != null,
                    onAddAccount = onAddAccount,
                    onSignOut = onSignOut,
                )
            }
            uiState.activeAccount?.let { account ->
                item {
                    PinLockRow(
                        account = account,
                        actions = accountLockActions,
                        modifier = Modifier.padding(top = 8.dp).restorableFocus(focusMemory, key = "pin"),
                    )
                }
            }
            uiState.activeAccount?.let { account ->
                item {
                    ListItem(
                        selected = false,
                        onClick = onOpenServerAddresses,
                        modifier = Modifier
                            .widthIn(max = ContentMaxWidth)
                            .restorableFocus(focusMemory, key = "serverAddresses"),
                        headlineContent = { Text(stringResource(R.string.server_addresses_title)) },
                        supportingContent = { Text(stringResource(R.string.settings_server_addresses_detail, account.serverName)) },
                    )
                }
            }
            if (uiState.accounts.size > 1) {
                item {
                    AskAccountRow(
                        enabled = uiState.askAccountOnStart,
                        onChange = accountLockActions.onAskOnStartChange,
                        modifier = Modifier.restorableFocus(focusMemory, key = "askOnStart"),
                    )
                }
            }
            item { SectionTitle(stringResource(R.string.settings_general)) }
            item {
                ChoiceSettingRow(
                    title = stringResource(R.string.settings_language),
                    value = stringResource(appLanguageText(appLanguage).first),
                    options = AppLanguage.entries,
                    isSelected = { it == appLanguage },
                    label = { stringResource(appLanguageText(it).first) },
                    optionDetail = { language -> appLanguageText(language).second?.let { stringResource(it) } },
                    onSelect = onAppLanguageChange,
                    modifier = Modifier
                        .widthIn(max = ContentMaxWidth)
                        .restorableFocus(focusMemory, key = "language"),
                )
            }
            item {
                // 选了马上换，不用重建页面
                ChoiceSettingRow(
                    title = stringResource(R.string.settings_theme),
                    value = stringResource(themeText(themeStyle).first),
                    options = KoiThemeStyle.entries,
                    isSelected = { it == themeStyle },
                    label = { stringResource(themeText(it).first) },
                    optionDetail = { style -> themeText(style).second?.let { stringResource(it) } },
                    onSelect = onThemeStyleChange,
                    modifier = Modifier
                        .padding(top = 8.dp)
                        .widthIn(max = ContentMaxWidth)
                        .focusRequester(themeRowFocus)
                        .restorableFocus(focusMemory, key = "theme"),
                )
            }
            item {
                ChoiceSettingRow(
                    title = stringResource(R.string.settings_ui_scale),
                    value = stringResource(uiScaleText(uiScale)),
                    options = UiScale.entries,
                    isSelected = { it == uiScale },
                    label = { stringResource(uiScaleText(it)) },
                    onSelect = onUiScaleChange,
                    modifier = Modifier
                        .padding(top = 8.dp)
                        .widthIn(max = ContentMaxWidth)
                        .restorableFocus(focusMemory, key = "uiScale"),
                    panelDescription = stringResource(R.string.settings_ui_scale_description),
                )
            }
            item {
                ChoiceSettingRow(
                    title = stringResource(R.string.settings_poster_size),
                    value = stringResource(posterSizeText(posterSize).first),
                    options = PosterSize.entries,
                    isSelected = { it == posterSize },
                    label = { stringResource(posterSizeText(it).first) },
                    // 每行几张是按标准的界面大小算的
                    optionDetail = { size -> stringResource(posterSizeText(size).second).takeIf { uiScale == UiScale.STANDARD } },
                    onSelect = onPosterSizeChange,
                    modifier = Modifier
                        .padding(top = 8.dp)
                        .widthIn(max = ContentMaxWidth)
                        .restorableFocus(focusMemory, key = "posterSize"),
                )
            }
            item {
                // 系统屏保要在电视自己的设置里选，这里说明在哪选，按下预览
                ListItem(
                    selected = false,
                    onClick = onPreviewScreensaver,
                    modifier = Modifier
                        .padding(top = 8.dp)
                        .widthIn(max = ContentMaxWidth)
                        .restorableFocus(focusMemory, key = "screensaver"),
                    headlineContent = { Text(stringResource(R.string.settings_screensaver)) },
                    supportingContent = { Text(stringResource(R.string.settings_screensaver_detail)) },
                )
            }
            item { SectionTitle(stringResource(R.string.settings_playback)) }
            item {
                ListItem(
                    selected = false,
                    onClick = { onAutoFrameRateChange(!uiState.autoFrameRate) },
                    modifier = Modifier
                        .widthIn(max = ContentMaxWidth)
                        .restorableFocus(focusMemory, key = "autoFrameRate"),
                    headlineContent = { Text(stringResource(R.string.settings_auto_frame_rate)) },
                    supportingContent = { Text(stringResource(R.string.settings_auto_frame_rate_detail)) },
                    // 整行可以按，开关只是显示状态
                    trailingContent = { Switch(checked = uiState.autoFrameRate, onCheckedChange = null) },
                )
            }
            item {
                ListItem(
                    selected = false,
                    onClick = { onMatchResolutionChange(!uiState.matchResolution) },
                    modifier = Modifier
                        .widthIn(max = ContentMaxWidth)
                        .restorableFocus(focusMemory, key = "matchResolution"),
                    headlineContent = { Text(stringResource(R.string.settings_match_resolution)) },
                    supportingContent = { Text(stringResource(R.string.settings_match_resolution_detail)) },
                    trailingContent = { Switch(checked = uiState.matchResolution, onCheckedChange = null) },
                )
            }
            item {
                ListItem(
                    selected = false,
                    onClick = { onAutoPlayNextChange(!uiState.autoPlayNext) },
                    modifier = Modifier
                        .widthIn(max = ContentMaxWidth)
                        .restorableFocus(focusMemory, key = "autoPlayNext"),
                    headlineContent = { Text(stringResource(R.string.settings_auto_play_next)) },
                    supportingContent = { Text(stringResource(R.string.settings_auto_play_next_detail)) },
                    trailingContent = { Switch(checked = uiState.autoPlayNext, onCheckedChange = null) },
                )
            }
            item {
                SkipSettingRow(
                    title = stringResource(R.string.settings_skip_intro),
                    mode = uiState.skipPreferences.intro,
                    onSelect = { mode -> onSkipPreferencesChange { it.copy(intro = mode) } },
                    modifier = Modifier.restorableFocus(focusMemory, key = "skipIntro"),
                )
            }
            item {
                SkipSettingRow(
                    title = stringResource(R.string.settings_skip_outro),
                    mode = uiState.skipPreferences.outro,
                    onSelect = { mode -> onSkipPreferencesChange { it.copy(outro = mode) } },
                    modifier = Modifier.restorableFocus(focusMemory, key = "skipOutro"),
                    panelDescription = stringResource(R.string.settings_skip_outro_detail),
                )
            }
            item {
                SkipSettingRow(
                    title = stringResource(R.string.settings_skip_preview),
                    mode = uiState.skipPreferences.preview,
                    onSelect = { mode -> onSkipPreferencesChange { it.copy(preview = mode) } },
                    modifier = Modifier.restorableFocus(focusMemory, key = "skipPreview"),
                )
            }
            item {
                SecondsSettingRow(
                    title = stringResource(R.string.settings_seek_back),
                    seconds = uiState.seekSeconds.back,
                    onSelect = { seconds -> onSeekSecondsChange { it.copy(back = seconds) } },
                    description = stringResource(R.string.settings_seek_back_description),
                    modifier = Modifier.restorableFocus(focusMemory, key = "seekBack"),
                )
            }
            item {
                SecondsSettingRow(
                    title = stringResource(R.string.settings_seek_forward),
                    seconds = uiState.seekSeconds.forward,
                    onSelect = { seconds -> onSeekSecondsChange { it.copy(forward = seconds) } },
                    description = stringResource(R.string.settings_seek_forward_description),
                    modifier = Modifier.restorableFocus(focusMemory, key = "seekForward"),
                )
            }
            item {
                SecondsSettingRow(
                    title = stringResource(R.string.settings_seek_step),
                    seconds = uiState.seekSeconds.step,
                    onSelect = { seconds -> onSeekSecondsChange { it.copy(step = seconds) } },
                    description = stringResource(R.string.settings_seek_step_description),
                    modifier = Modifier.restorableFocus(focusMemory, key = "seekStep"),
                )
            }
            item {
                SecondsSettingRow(
                    title = stringResource(R.string.settings_resume_rewind),
                    seconds = uiState.resumeRewindSeconds,
                    onSelect = onResumeRewindChange,
                    description = stringResource(R.string.settings_resume_rewind_description),
                    modifier = Modifier.restorableFocus(focusMemory, key = "resumeRewind"),
                    options = RESUME_REWIND_OPTIONS,
                    zeroText = stringResource(R.string.settings_resume_rewind_off),
                )
            }
            item {
                ListItem(
                    selected = false,
                    onClick = { onPauseInfoChange(!uiState.pauseInfo) },
                    modifier = Modifier
                        .widthIn(max = ContentMaxWidth)
                        .restorableFocus(focusMemory, key = "pauseInfo"),
                    headlineContent = { Text(stringResource(R.string.settings_pause_info)) },
                    supportingContent = { Text(stringResource(R.string.settings_pause_info_detail)) },
                    trailingContent = { Switch(checked = uiState.pauseInfo, onCheckedChange = null) },
                )
            }
            item {
                ChoiceSettingRow(
                    title = stringResource(R.string.settings_dialogue_boost),
                    value = dialogueBoostText(uiState.dialogueBoost),
                    options = DialogueBoost.entries,
                    isSelected = { it == uiState.dialogueBoost },
                    label = { dialogueBoostText(it) },
                    onSelect = onDialogueBoostChange,
                    panelDescription = stringResource(R.string.settings_dialogue_boost_detail),
                    modifier = Modifier
                        .widthIn(max = ContentMaxWidth)
                        .restorableFocus(focusMemory, key = "dialogueBoost"),
                )
            }
            item {
                ListItem(
                    selected = false,
                    onClick = { onNightModeChange(!uiState.nightMode) },
                    modifier = Modifier
                        .widthIn(max = ContentMaxWidth)
                        .restorableFocus(focusMemory, key = "nightMode"),
                    headlineContent = { Text(stringResource(R.string.settings_night_mode)) },
                    supportingContent = { Text(stringResource(R.string.settings_night_mode_detail)) },
                    trailingContent = { Switch(checked = uiState.nightMode, onCheckedChange = null) },
                )
            }
            audioPassthroughItems(uiState.audioPassthrough, onAudioPassthroughChange, focusMemory)
            item {
                ListItem(
                    selected = false,
                    onClick = { onDolbyDigitalOutputChange(!uiState.dolbyDigitalOutput) },
                    modifier = Modifier
                        .widthIn(max = ContentMaxWidth)
                        .restorableFocus(focusMemory, key = "dolbyDigitalOutput"),
                    headlineContent = { Text(stringResource(R.string.settings_dolby_digital)) },
                    supportingContent = {
                        val ac3Allowed = uiState.audioPassthrough.allows(PassthroughFormat.AC3)
                        Text(stringResource(if (ac3Allowed) R.string.settings_dolby_digital_detail else R.string.settings_dolby_digital_ac3_off))
                    },
                    trailingContent = { Switch(checked = uiState.dolbyDigitalOutput, onCheckedChange = null) },
                )
            }
            item {
                ChoiceSettingRow(
                    title = stringResource(R.string.settings_default_quality),
                    value = streamQualityText(uiState.defaultQuality),
                    options = StreamQuality.entries,
                    isSelected = { it == uiState.defaultQuality },
                    label = { streamQualityText(it) },
                    onSelect = onDefaultQualityChange,
                    panelDescription = stringResource(R.string.settings_default_quality_detail),
                    modifier = Modifier
                        .widthIn(max = ContentMaxWidth)
                        .restorableFocus(focusMemory, key = "defaultQuality"),
                )
            }
            item {
                ListItem(
                    selected = false,
                    onClick = { onLowerQualityOnSlowNetworkChange(!uiState.lowerQualityOnSlowNetwork) },
                    modifier = Modifier
                        .widthIn(max = ContentMaxWidth)
                        .restorableFocus(focusMemory, key = "lowerQualityOnSlowNetwork"),
                    headlineContent = { Text(stringResource(R.string.settings_lower_quality_on_slow_network)) },
                    supportingContent = { Text(stringResource(R.string.settings_lower_quality_on_slow_network_detail)) },
                    trailingContent = { Switch(checked = uiState.lowerQualityOnSlowNetwork, onCheckedChange = null) },
                )
            }
            item {
                // 账号不能转码视频时交给服务器这一项不起作用，当作自动
                val hdrModes = HdrVideoMode.entries.filter { uiState.canTranscodeVideo || it != HdrVideoMode.SDR_ON_SERVER }
                val hdrVideo = uiState.hdrVideo.takeIf { it in hdrModes } ?: HdrVideoMode.AUTO
                ChoiceSettingRow(
                    title = stringResource(R.string.settings_hdr_video),
                    value = stringResource(hdrVideoText(hdrVideo).first),
                    options = hdrModes,
                    isSelected = { it == hdrVideo },
                    label = { stringResource(hdrVideoText(it).first) },
                    optionDetail = { stringResource(hdrVideoText(it).second) },
                    onSelect = onHdrVideoChange,
                    panelDescription = stringResource(R.string.settings_hdr_video_detail),
                    modifier = Modifier
                        .widthIn(max = ContentMaxWidth)
                        .restorableFocus(focusMemory, key = "hdrVideo"),
                )
            }
            // 没有传过字幕时不列出。刚清除时保留这一行，焦点不会跳走
            if (localSubtitles != null && (localSubtitles.count > 0 || clearedLocalSubtitles)) {
                item {
                    LocalSubtitlesRow(
                        usage = localSubtitles,
                        onClear = {
                            clearedLocalSubtitles = true
                            onClearLocalSubtitles()
                        },
                        modifier = Modifier.restorableFocus(focusMemory, key = "localSubtitles"),
                    )
                }
            }
            item {
                val records = uiState.slowDecodingRecords
                ListItem(
                    selected = false,
                    // 没有记录时没什么可清除的。不禁用：清除后这一行还有焦点，禁用了焦点会跳走
                    onClick = { if (records > 0) onClearDecodeRecords() },
                    modifier = Modifier
                        .widthIn(max = ContentMaxWidth)
                        .restorableFocus(focusMemory, key = "decodeRecords"),
                    headlineContent = { Text(stringResource(R.string.settings_decode_records)) },
                    supportingContent = {
                        Text(
                            when {
                                records > 0 && uiState.canTranscodeVideo ->
                                    pluralStringResource(R.plurals.settings_decode_records_count, records, records)
                                records > 0 -> pluralStringResource(R.plurals.settings_decode_records_count_local, records, records)
                                uiState.canTranscodeVideo -> stringResource(R.string.settings_decode_records_empty)
                                else -> stringResource(R.string.settings_decode_records_empty_local)
                            },
                        )
                    },
                )
            }
            item {
                ChoiceSettingRow(
                    title = stringResource(R.string.settings_audio_language),
                    value = audioLanguageText(uiState.languages.audio),
                    options = listOf(null) + LanguagePreference.AUDIO_LANGUAGES,
                    isSelected = { it == uiState.languages.audio },
                    label = { audioLanguageText(it) },
                    onSelect = { onLanguagesChange(uiState.languages.copy(audio = it)) },
                    panelDescription = stringResource(R.string.settings_audio_language_detail),
                    modifier = Modifier
                        .widthIn(max = ContentMaxWidth)
                        .restorableFocus(focusMemory, key = "audioLanguage"),
                )
            }
            item {
                ChoiceSettingRow(
                    title = stringResource(R.string.settings_subtitle_language),
                    value = subtitleLanguageText(uiState.languages.subtitle),
                    options = listOf(null, LanguagePreference.SUBTITLES_OFF) + LanguagePreference.SUBTITLE_LANGUAGES,
                    isSelected = { it == uiState.languages.subtitle },
                    label = { subtitleLanguageText(it) },
                    onSelect = { onLanguagesChange(uiState.languages.copy(subtitle = it)) },
                    panelDescription = stringResource(R.string.settings_subtitle_language_detail),
                    modifier = Modifier
                        .widthIn(max = ContentMaxWidth)
                        .restorableFocus(focusMemory, key = "subtitleLanguage"),
                )
            }
            // 选了具体语言才用得上
            if (uiState.languages.subtitle != null && uiState.languages.subtitle != LanguagePreference.SUBTITLES_OFF) {
                item {
                    val hideOthers = uiState.languages.hideOtherSubtitles
                    ListItem(
                        selected = false,
                        onClick = { onLanguagesChange(uiState.languages.copy(hideOtherSubtitles = !hideOthers)) },
                        modifier = Modifier
                            .widthIn(max = ContentMaxWidth)
                            .restorableFocus(focusMemory, key = "hideOtherSubtitles"),
                        headlineContent = { Text(stringResource(R.string.settings_hide_other_subtitles)) },
                        supportingContent = { Text(stringResource(R.string.settings_hide_other_subtitles_detail)) },
                        trailingContent = { Switch(checked = hideOthers, onCheckedChange = null) },
                    )
                }
            }
            item {
                ChoiceSettingRow(
                    title = stringResource(R.string.settings_secondary_subtitle_position),
                    value = stringResource(secondaryPositionText(uiState.secondarySubtitlePosition).first),
                    options = SecondarySubtitlePosition.entries,
                    isSelected = { it == uiState.secondarySubtitlePosition },
                    label = { stringResource(secondaryPositionText(it).first) },
                    optionDetail = { stringResource(secondaryPositionText(it).second) },
                    onSelect = onSecondarySubtitlePositionChange,
                    panelDescription = stringResource(R.string.settings_secondary_subtitle_position_detail),
                    modifier = Modifier
                        .widthIn(max = ContentMaxWidth)
                        .restorableFocus(focusMemory, key = "secondarySubtitlePosition"),
                )
            }
            item {
                ListItem(
                    selected = false,
                    onClick = onOpenTextSubtitleStyle,
                    modifier = Modifier
                        .padding(top = 8.dp)
                        .widthIn(max = ContentMaxWidth)
                        .restorableFocus(focusMemory, key = "textSubtitleStyle"),
                    headlineContent = { Text(stringResource(R.string.settings_text_subtitle_style)) },
                    supportingContent = { Text(textSubtitleStyleSummary(uiState.textSubtitleStyle)) },
                )
            }
            item {
                ListItem(
                    selected = false,
                    onClick = onOpenFonts,
                    modifier = Modifier
                        .padding(top = 8.dp)
                        .widthIn(max = ContentMaxWidth)
                        .restorableFocus(focusMemory, key = "fonts"),
                    headlineContent = { Text(stringResource(R.string.settings_fonts)) },
                    supportingContent = { Text(stringResource(R.string.settings_fonts_detail)) },
                )
            }
            item {
                ListItem(
                    selected = false,
                    onClick = onOpenRemoteKeys,
                    modifier = Modifier
                        .padding(top = 8.dp)
                        .widthIn(max = ContentMaxWidth)
                        .restorableFocus(focusMemory, key = "remoteKeys"),
                    headlineContent = { Text(stringResource(R.string.settings_remote_keys)) },
                    supportingContent = { Text(stringResource(R.string.settings_remote_keys_detail)) },
                )
            }
            item {
                ListItem(
                    selected = false,
                    onClick = onOpenHomeLayout,
                    modifier = Modifier
                        .padding(top = 8.dp)
                        .widthIn(max = ContentMaxWidth)
                        .restorableFocus(focusMemory, key = "homeLayout"),
                    headlineContent = { Text(stringResource(R.string.settings_home_layout)) },
                    supportingContent = { Text(stringResource(R.string.settings_home_layout_detail)) },
                )
            }
            item {
                ListItem(
                    selected = false,
                    onClick = onOpenTransfer,
                    modifier = Modifier
                        .padding(top = 8.dp)
                        .widthIn(max = ContentMaxWidth)
                        .restorableFocus(focusMemory, key = "transfer"),
                    headlineContent = { Text(stringResource(R.string.settings_transfer)) },
                    supportingContent = { Text(stringResource(R.string.settings_transfer_detail)) },
                )
            }
            item { SectionTitle(stringResource(R.string.settings_about)) }
            item { InfoRow(label = stringResource(R.string.settings_app_version), value = appVersion) }
            uiState.activeAccount?.let { account ->
                item {
                    InfoRow(
                        label = stringResource(R.string.settings_server),
                        value = stringResource(
                            R.string.settings_server_detail,
                            account.serverName,
                            account.serverType.productName,
                            account.serverVersion,
                        ),
                    )
                }
            }
            updateItems(
                state = update,
                actions = updateActions,
                focusMemory = focusMemory,
                onCheck = {
                    updateCheck = UpdateCheckRequest.REQUESTED
                    updateActions.onCheck()
                },
                onOpenUpdate = { updateDialog = it },
            )
            if (uiState.errorReportsAvailable) {
                item {
                    ListItem(
                        selected = false,
                        onClick = { onErrorReportsChange(!uiState.errorReportsEnabled) },
                        modifier = Modifier
                            .padding(top = 8.dp)
                            .widthIn(max = ContentMaxWidth)
                            .restorableFocus(focusMemory, key = "errorReports"),
                        headlineContent = { Text(stringResource(R.string.settings_error_reports)) },
                        supportingContent = { Text(stringResource(R.string.settings_error_reports_detail)) },
                        trailingContent = { Switch(checked = uiState.errorReportsEnabled, onCheckedChange = null) },
                    )
                }
            }
            item {
                ListItem(
                    selected = false,
                    onClick = onOpenDevice,
                    modifier = Modifier
                        .padding(top = 8.dp)
                        .widthIn(max = ContentMaxWidth)
                        .restorableFocus(focusMemory, key = "device"),
                    headlineContent = { Text(stringResource(R.string.settings_device)) },
                    supportingContent = { Text(stringResource(R.string.settings_device_detail)) },
                )
            }
            item {
                ListItem(
                    selected = false,
                    onClick = { onOpenLegalDocument(LegalDocument.PRIVACY) },
                    modifier = Modifier
                        .padding(top = 8.dp)
                        .widthIn(max = ContentMaxWidth)
                        .restorableFocus(focusMemory, key = "privacyPolicy"),
                    headlineContent = { Text(stringResource(R.string.settings_privacy_policy)) },
                    supportingContent = { Text(stringResource(R.string.settings_privacy_policy_detail)) },
                )
            }
            item {
                ListItem(
                    selected = false,
                    onClick = { onOpenLegalDocument(LegalDocument.TERMS) },
                    modifier = Modifier
                        .padding(top = 8.dp)
                        .widthIn(max = ContentMaxWidth)
                        .restorableFocus(focusMemory, key = "terms"),
                    headlineContent = { Text(stringResource(R.string.settings_terms)) },
                    supportingContent = { Text(stringResource(R.string.settings_terms_detail)) },
                )
            }
            item {
                ListItem(
                    selected = false,
                    onClick = onOpenLicenses,
                    modifier = Modifier
                        .padding(top = 8.dp)
                        .widthIn(max = ContentMaxWidth)
                        .restorableFocus(focusMemory, key = "licenses"),
                    headlineContent = { Text(stringResource(R.string.settings_licenses)) },
                    supportingContent = { Text(stringResource(R.string.settings_licenses_detail)) },
                )
            }
        }
    }
    unlocking?.let { account ->
        EnterPinDialog(
            userName = account.userName,
            onPin = { pin -> accountLockActions.onUnlock(account.key, pin).also { if (it) unlocking = null } },
            onDismiss = { unlocking = null },
        )
    }
    SettingsUpdateDialog(
        state = update,
        actions = updateActions,
        update = updateDialog,
        request = updateCheck,
        onRequestChange = { updateCheck = it },
        onClose = { updateDialog = null },
        onOpen = { updateDialog = it },
    )
}

/** 音频直通；选了按格式时下面再列出每种格式的开关。 */
private fun LazyListScope.audioPassthroughItems(
    passthrough: AudioPassthrough,
    onChange: ((AudioPassthrough) -> AudioPassthrough) -> Unit,
    focusMemory: FocusMemory,
) {
    item {
        ChoiceSettingRow(
            title = stringResource(R.string.settings_passthrough),
            value = stringResource(passthroughModeText(passthrough.mode).first),
            options = PassthroughMode.entries,
            isSelected = { it == passthrough.mode },
            label = { stringResource(passthroughModeText(it).first) },
            optionDetail = { stringResource(passthroughModeText(it).second) },
            onSelect = { mode -> onChange { it.copy(mode = mode) } },
            panelDescription = stringResource(R.string.settings_passthrough_description),
            modifier = Modifier
                .widthIn(max = ContentMaxWidth)
                .restorableFocus(focusMemory, key = "passthrough"),
        )
    }
    if (passthrough.mode != PassthroughMode.CUSTOM) return
    items(PassthroughFormat.entries, key = { "passthrough/$it" }) { format ->
        val selected = passthrough.isSelected(format)
        ListItem(
            selected = false,
            onClick = { onChange { it.withSelected(format, !selected) } },
            modifier = Modifier
                .widthIn(max = ContentMaxWidth)
                .restorableFocus(focusMemory, key = "passthrough/$format"),
            headlineContent = { Text(stringResource(R.string.settings_passthrough_format, passthroughFormatText(format))) },
            trailingContent = { Switch(checked = selected, onCheckedChange = null) },
        )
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

/**
 * 添加账号和退出当前账号。从上面的账号列表按下键先到“添加账号”，不会一下落到退出上；
 * 退出要按两次：第一次只把按钮换成确认的文字，焦点离开或过几秒后恢复原样。
 */
@Composable
private fun AccountActions(
    focusMemory: FocusMemory,
    signingOut: Boolean,
    canSignOut: Boolean,
    onAddAccount: () -> Unit,
    onSignOut: () -> Unit,
) {
    val addAccount = remember { FocusRequester() }
    var confirming by remember { mutableStateOf(false) }
    LaunchedEffect(confirming) {
        if (confirming) {
            delay(SIGN_OUT_CONFIRM_MS)
            confirming = false
        }
    }
    Row(
        modifier = Modifier
            .padding(top = 8.dp)
            .focusRestorer(addAccount)
            .focusGroup(),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Button(
            onClick = onAddAccount,
            enabled = !signingOut,
            modifier = Modifier
                .focusRequester(addAccount)
                .restorableFocus(focusMemory, key = "add"),
        ) {
            Text(stringResource(R.string.settings_add_account))
        }
        Button(
            onClick = { if (confirming) onSignOut() else confirming = true },
            enabled = !signingOut && canSignOut,
            modifier = Modifier
                .restorableFocus(focusMemory, key = "signOut")
                .onFocusChanged { if (!it.isFocused) confirming = false },
        ) {
            val label = when {
                signingOut -> R.string.settings_signing_out
                confirming -> R.string.settings_sign_out_confirm
                else -> R.string.settings_sign_out
            }
            Text(stringResource(label))
        }
    }
}

/** 按了一次“退出当前账号”后，等第二次确认的时间。 */
private const val SIGN_OUT_CONFIRM_MS = 5_000L

/** 一节的标题，下面是一组设置。 */
@Composable
internal fun SectionTitle(text: String) {
    Text(
        text = text,
        modifier = Modifier.padding(top = 24.dp, bottom = 4.dp),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun AccountRow(account: AccountItem, onClick: () -> Unit, modifier: Modifier = Modifier) {
    ListItem(
        selected = account.isActive,
        onClick = onClick,
        modifier = modifier.widthIn(max = ContentMaxWidth),
        leadingContent = { KoiIcon(icon = KoiIcons.Account, contentDescription = null, filled = account.isActive) },
        headlineContent = { Text(text = account.userName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Text(
                text = stringResource(R.string.settings_account_server, account.serverName, account.serverAddress),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        trailingContent = when {
            account.isActive -> {
                { Text(stringResource(R.string.settings_account_current)) }
            }
            account.locked -> {
                { KoiIcon(icon = KoiIcons.Lock, contentDescription = stringResource(R.string.settings_account_locked)) }
            }
            else -> null
        },
    )
}

/** 只读的一行：左边说明，右边内容。不能获得焦点。 */
@Composable
private fun InfoRow(label: String, value: String) {
    Column(modifier = Modifier.widthIn(max = ContentMaxWidth).padding(vertical = 4.dp)) {
        Text(text = label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text = value, style = MaterialTheme.typography.bodyLarge)
    }
}

private fun uiScaleText(scale: UiScale): Int = when (scale) {
    UiScale.SMALL -> R.string.settings_ui_scale_small
    UiScale.STANDARD -> R.string.settings_ui_scale_standard
    UiScale.LARGE -> R.string.settings_ui_scale_large
    UiScale.EXTRA_LARGE -> R.string.settings_ui_scale_extra_large
}

/** 名称和每行大约几张海报，张数见媒体库页的 gridCellMinWidth。 */
private fun posterSizeText(size: PosterSize): Pair<Int, Int> = when (size) {
    PosterSize.SMALL -> R.string.settings_poster_size_small to R.string.settings_poster_size_small_detail
    PosterSize.MEDIUM -> R.string.settings_poster_size_medium to R.string.settings_poster_size_medium_detail
    PosterSize.LARGE -> R.string.settings_poster_size_large to R.string.settings_poster_size_large_detail
}

/** “续播时后退”可以选的秒数，0 是不退。 */
private val RESUME_REWIND_OPTIONS = listOf(0, 5, 10, 30)

/** 选几秒的一行；[zeroText] 是 0 秒显示的文字。 */
@Composable
private fun SecondsSettingRow(
    title: String,
    seconds: Int,
    onSelect: (Int) -> Unit,
    description: String,
    modifier: Modifier = Modifier,
    options: List<Int> = SeekSeconds.OPTIONS,
    zeroText: String? = null,
) {
    val text: @Composable (Int) -> String = { value ->
        zeroText?.takeIf { value == 0 } ?: stringResource(R.string.settings_seconds, value.toString())
    }
    ChoiceSettingRow(
        title = title,
        value = text(seconds),
        options = options,
        isSelected = { it == seconds },
        label = text,
        onSelect = onSelect,
        panelDescription = description,
        modifier = modifier.widthIn(max = ContentMaxWidth),
    )
}

@Composable
private fun SkipSettingRow(
    title: String,
    mode: SkipMode,
    onSelect: (SkipMode) -> Unit,
    modifier: Modifier = Modifier,
    panelDescription: String? = null,
) {
    ChoiceSettingRow(
        title = title,
        value = stringResource(skipModeText(mode).first),
        options = SkipMode.entries,
        isSelected = { it == mode },
        label = { stringResource(skipModeText(it).first) },
        optionDetail = { stringResource(skipModeText(it).second) },
        onSelect = onSelect,
        modifier = modifier.widthIn(max = ContentMaxWidth),
        panelDescription = panelDescription,
    )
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
        modifier = modifier
            .widthIn(max = ContentMaxWidth)
            .onFocusChanged { if (!it.hasFocus) confirming = false },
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

private fun skipModeText(mode: SkipMode): Pair<Int, Int> = when (mode) {
    SkipMode.ASK -> R.string.settings_skip_ask to R.string.settings_skip_ask_detail
    SkipMode.AUTO -> R.string.settings_skip_auto to R.string.settings_skip_auto_detail
    SkipMode.NEVER -> R.string.settings_skip_never to R.string.settings_skip_never_detail
}

/** 主题的名称和说明；下面几个也一样，没有说明时是 null。 */
private fun themeText(style: KoiThemeStyle): Pair<Int, Int?> = when (style) {
    KoiThemeStyle.BLUE -> R.string.theme_blue to R.string.theme_blue_detail
    KoiThemeStyle.KOI_RED -> R.string.theme_koi_red to null
    KoiThemeStyle.MATCHA -> R.string.theme_matcha to null
    KoiThemeStyle.LAVENDER -> R.string.theme_lavender to null
    KoiThemeStyle.BLACK -> R.string.theme_black to R.string.theme_black_detail
}

private fun appLanguageText(language: AppLanguage): Pair<Int, Int?> = when (language) {
    AppLanguage.SYSTEM -> R.string.settings_language_system to R.string.settings_language_system_detail
    AppLanguage.ENGLISH -> R.string.settings_language_english to null
    AppLanguage.SIMPLIFIED_CHINESE -> R.string.settings_language_simplified_chinese to null
    AppLanguage.TRADITIONAL_CHINESE -> R.string.settings_language_traditional_chinese to null
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
private fun audioLanguageText(language: String?): String =
    languageDisplayName(language, LocalConfiguration.current.locales[0]) ?: stringResource(R.string.settings_language_server)

@Composable
private fun subtitleLanguageText(language: String?): String =
    if (language == LanguagePreference.SUBTITLES_OFF) stringResource(R.string.settings_subtitle_language_off) else audioLanguageText(language)

private fun hdrVideoText(mode: HdrVideoMode): Pair<Int, Int> = when (mode) {
    HdrVideoMode.AUTO -> R.string.hdr_video_auto to R.string.hdr_video_auto_detail
    HdrVideoMode.ORIGINAL -> R.string.hdr_video_original to R.string.hdr_video_original_detail
    HdrVideoMode.SDR_ON_DEVICE -> R.string.hdr_video_device to R.string.hdr_video_device_detail
    HdrVideoMode.SDR_ON_SERVER -> R.string.hdr_video_sdr to R.string.hdr_video_sdr_detail
}

private fun secondaryPositionText(position: SecondarySubtitlePosition): Pair<Int, Int> = when (position) {
    SecondarySubtitlePosition.AVOID -> R.string.secondary_position_avoid to R.string.secondary_position_avoid_detail
    SecondarySubtitlePosition.ABOVE -> R.string.secondary_position_above to R.string.secondary_position_above_detail
    SecondarySubtitlePosition.BELOW -> R.string.secondary_position_below to R.string.secondary_position_below_detail
    SecondarySubtitlePosition.TOP -> R.string.secondary_position_top to R.string.secondary_position_top_detail
}

@Preview(device = "id:tv_1080p")
@Composable
private fun SettingsPreview() {
    KoiTheme {
        SettingsContent(
            uiState = SettingsUiState(
                accounts = listOf(
                    AccountItem("s/1", "小明", "家里的服务器", "http://192.168.1.10:8096", ServerType.JELLYFIN, "12.4.0", true),
                    AccountItem("s/2", "小红", "家里的服务器", "http://192.168.1.10:8096", ServerType.JELLYFIN, "12.4.0", false),
                ),
            ),
            appVersion = "0.8.0·64 位",
            appLanguage = AppLanguage.SYSTEM,
            themeStyle = KoiThemeStyle.BLUE,
            onThemeStyleChange = {},
            posterSize = PosterSize.MEDIUM,
            onPosterSizeChange = {},
            uiScale = UiScale.STANDARD,
            onUiScaleChange = {},
            onAppLanguageChange = {},
            onSwitchAccount = {},
            onAddAccount = {},
            onSignOut = {},
            onAutoFrameRateChange = {},
            onMatchResolutionChange = {},
            onAutoPlayNextChange = {},
            onPauseInfoChange = {},
            onNightModeChange = {},
            onAudioPassthroughChange = {},
            onDolbyDigitalOutputChange = {},
            onDialogueBoostChange = {},
            onSkipPreferencesChange = {},
            onSeekSecondsChange = {},
            onResumeRewindChange = {},
            onLanguagesChange = {},
            onLowerQualityOnSlowNetworkChange = {},
            onDefaultQualityChange = {},
            onSecondarySubtitlePositionChange = {},
            onClearDecodeRecords = {},
            localSubtitles = LocalSubtitleUsage(3, 1_200_000),
            onClearLocalSubtitles = {},
            onHdrVideoChange = {},
            onErrorReportsChange = {},
            onOpenTextSubtitleStyle = {},
            onOpenFonts = {},
            onOpenRemoteKeys = {},
            onOpenHomeLayout = {},
            onOpenServerAddresses = {},
            onOpenTransfer = {},
            onPreviewScreensaver = {},
            onOpenDevice = {},
            onOpenLicenses = {},
            onOpenLegalDocument = {},
        )
    }
}
