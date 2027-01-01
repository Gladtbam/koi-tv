package io.github.gladtbam.koi.feature.settings.search

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.data.update.UpdateStatus
import io.github.gladtbam.koi.core.designsystem.component.KoiTextField
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.designsystem.theme.KoiThemeSetting
import io.github.gladtbam.koi.core.ui.ActionListItem
import io.github.gladtbam.koi.core.ui.LetterKeyboard
import io.github.gladtbam.koi.core.ui.RestoreFocusEffect
import io.github.gladtbam.koi.core.ui.announced
import io.github.gladtbam.koi.core.ui.focusMemoryContainer
import io.github.gladtbam.koi.core.ui.joinWithDot
import io.github.gladtbam.koi.core.ui.letterKeyOf
import io.github.gladtbam.koi.core.ui.letterKeyboardWidth
import io.github.gladtbam.koi.core.ui.press
import io.github.gladtbam.koi.core.ui.refocusWhenGone
import io.github.gladtbam.koi.core.ui.rememberFocusMemory
import io.github.gladtbam.koi.core.ui.restorableFocus
import io.github.gladtbam.koi.core.ui.returnFocusToLast
import io.github.gladtbam.koi.core.ui.scrollToRestored
import io.github.gladtbam.koi.core.ui.spokenNow
import io.github.gladtbam.koi.core.ui.tryRequestFocus
import io.github.gladtbam.koi.feature.settings.R
import io.github.gladtbam.koi.feature.settings.SettingsCategory
import io.github.gladtbam.koi.feature.settings.SettingsViewModel
import io.github.gladtbam.koi.feature.settings.category.DeviceOptionsViewModel
import io.github.gladtbam.koi.feature.settings.category.offersBufferPlaces
import io.github.gladtbam.koi.feature.settings.quickconnect.QuickConnectApprovalViewModel
import io.github.gladtbam.koi.feature.settings.titleRes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * 搜索设置：左边输入几个字或拼音首字母，右边列出对得上的设置，按下打开它所在的分类，焦点在那一行上。
 * 从那里返回时输入的文字和焦点都还在。
 */
@Composable
fun SettingsSearchScreen(
    onOpen: (category: SettingsCategory, row: String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val shown = settingsShown(viewModel)
    val resources = LocalResources.current
    val index by produceState<List<IndexedSetting>?>(null, resources) {
        value = withContext(Dispatchers.Default) { SETTING_ENTRIES.index(resources) }
    }
    SettingsSearchContent(index, shown, onOpen, modifier)
}

@Composable
private fun settingsShown(
    viewModel: SettingsViewModel,
    device: DeviceOptionsViewModel = hiltViewModel(),
    quickConnect: QuickConnectApprovalViewModel = hiltViewModel(),
): SettingsShown {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val updates by viewModel.updateState.collectAsStateWithLifecycle()
    val localNetworkBlocked by viewModel.localNetworkBlocked.collectAsStateWithLifecycle()
    val quickConnectAvailable by quickConnect.available.collectAsStateWithLifecycle()
    val volumes by device.bufferPlaces.volumes.collectAsStateWithLifecycle()
    return SettingsShown(
        playback = uiState.playback,
        themeMode = KoiThemeSetting.get(LocalContext.current).mode,
        severalAccounts = uiState.accounts.size > 1,
        administrator = uiState.activeAccount?.administrator == true,
        quickConnect = quickConnectAvailable == true,
        localNetworkBlocked = localNetworkBlocked,
        bufferSizes = device.bufferSizes.size > 1,
        bufferPlaces = offersBufferPlaces(volumes, uiState.playback.bufferVolume),
        updates = updates.status != UpdateStatus.Unavailable,
        errorReports = uiState.errorReportsAvailable,
    )
}

/** [index] 还没建好时为 null。 */
@Composable
internal fun SettingsSearchContent(
    index: List<IndexedSetting>?,
    shown: SettingsShown,
    onOpen: (category: SettingsCategory, row: String) -> Unit,
    modifier: Modifier = Modifier,
    textState: TextFieldState = rememberTextFieldState(),
) {
    val focusMemory = rememberFocusMemory()
    val listState = rememberLazyListState()
    val currentIndex by rememberUpdatedState(index)
    RestoreFocusEffect(focusMemory, Unit) {
        // 从一项设置返回：等结果列出来，再把焦点放回那一项
        if (focusMemory.restoreKey?.startsWith(RESULT_PREFIX) != true) return@RestoreFocusEffect
        snapshotFlow { currentIndex }.first { it != null }
        listState.scrollToRestored(focusMemory)
    }
    val query = textState.text.toString()
    val results = remember(index, query, shown) {
        SettingsMatcher.match(index.orEmpty(), query).mapNotNull { setting ->
            setting.entry.rowIn(shown)?.let { FoundSetting(setting, it) }
        }
    }
    val inputArea = remember { FocusRequester() }
    var inResults by remember { mutableStateOf(false) }
    Surface(
        modifier = modifier.fillMaxSize().announced(stringResource(R.string.settings_search)),
        // 键盘上没有焦点的键是 surface 色，底色也用它就看不出来了
        colors = SurfaceDefaults.colors(containerColor = MaterialTheme.colorScheme.background),
    ) {
        Row(
            modifier = Modifier
                .focusMemoryContainer(focusMemory)
                .focusGroup()
                .onKeyEvent { event ->
                    val key = letterKeyOf(event) ?: return@onKeyEvent false
                    // 焦点在结果上时，文字一变结果就换掉了
                    if (inResults) inputArea.tryRequestFocus()
                    textState.press(key)
                    true
                },
        ) {
            Column(
                modifier = Modifier
                    .padding(start = KoiDimens.SafeAreaHorizontal, top = KoiDimens.SafeAreaVertical)
                    .width(letterKeyboardWidth())
                    .focusRequester(inputArea)
                    .returnFocusToLast(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                KoiTextField(
                    state = textState,
                    label = stringResource(R.string.settings_search),
                    placeholder = stringResource(R.string.settings_search_placeholder),
                    imeAction = ImeAction.Search,
                    onImeAction = {},
                    modifier = Modifier.restorableFocus(focusMemory, key = "field"),
                )
                LetterKeyboard(onKey = textState::press, focusMemory = focusMemory)
            }
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .refocusWhenGone(
                        memory = focusMemory,
                        replacement = { gone -> gone.takeIf { key -> results.none { it.key == key } } },
                        onEmpty = { inputArea.tryRequestFocus() },
                    )
                    .onFocusChanged { inResults = it.hasFocus }
                    // 在第一项上按上键时留在原处，不跳到左上角的输入框
                    .focusProperties {
                        onExit = { if (requestedFocusDirection == FocusDirection.Up) cancelFocusChange() }
                    }
                    .returnFocusToLast(),
                state = listState,
                contentPadding = PaddingValues(
                    start = 32.dp,
                    end = KoiDimens.SafeAreaHorizontal,
                    top = KoiDimens.SafeAreaVertical,
                    bottom = KoiDimens.SafeAreaVertical,
                ),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (results.isEmpty()) item(key = "status") { Status(query, searched = index != null) }
                items(results, key = { it.key }) { found ->
                    ActionListItem(
                        onClick = { onOpen(found.setting.entry.category, found.row) },
                        modifier = Modifier
                            .restorableFocus(focusMemory, key = found.key),
                        headlineContent = { Text(found.setting.title) },
                        supportingContent = {
                            Text(
                                text = joinWithDot(
                                    listOfNotNull(
                                        stringResource(found.setting.entry.category.titleRes),
                                        found.setting.detail,
                                    ),
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                    )
                }
            }
        }
        if (query.isNotBlank() && results.isNotEmpty()) {
            Spacer(
                Modifier.spokenNow(pluralStringResource(R.plurals.settings_search_found, results.size, results.size)),
            )
        }
    }
}

/** 一项搜到的设置，和打开后焦点放在哪一行。 */
private class FoundSetting(val setting: IndexedSetting, val row: String) {
    val key = "$RESULT_PREFIX${setting.entry.category}/${setting.entry.row}"
}

private const val RESULT_PREFIX = "result/"

/** 没有结果时写在右边：还没输入，或者没找到。 */
@Composable
private fun Status(query: String, searched: Boolean) {
    val none = query.isNotBlank() && searched
    val text = if (none) {
        stringResource(R.string.settings_search_none, query.trim())
    } else {
        stringResource(R.string.settings_search_hint)
    }
    Text(
        text = text,
        modifier = Modifier.spokenNow(text.takeIf { none }),
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
