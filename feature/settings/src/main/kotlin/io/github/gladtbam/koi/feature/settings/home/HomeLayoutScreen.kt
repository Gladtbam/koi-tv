package io.github.gladtbam.koi.feature.settings.home

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.data.StartLibrary
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.ui.ActionListItem
import io.github.gladtbam.koi.core.ui.ChoicePanel
import io.github.gladtbam.koi.core.ui.ChoiceSettingRow
import io.github.gladtbam.koi.core.ui.FocusMemory
import io.github.gladtbam.koi.core.ui.RestoreFocusEffect
import io.github.gladtbam.koi.core.ui.SwitchListItem
import io.github.gladtbam.koi.core.ui.joinWithDot
import io.github.gladtbam.koi.core.ui.rememberFocusMemory
import io.github.gladtbam.koi.core.ui.restorableFocus
import io.github.gladtbam.koi.core.ui.tryRequestFocus
import io.github.gladtbam.koi.feature.settings.R
import io.github.gladtbam.koi.feature.settings.RenameDialog
import io.github.gladtbam.koi.feature.settings.SectionTitle
import io.github.gladtbam.koi.feature.settings.SettingsListPage

/**
 * 设置里的“首页和侧栏”：按下首页的一行，从右侧选显示或不显示、上下移动；面板不收起，可以连续移动。
 * 侧栏的媒体库按确认键切换显示。
 */
@Composable
fun HomeLayoutScreen(modifier: Modifier = Modifier, viewModel: HomeLayoutViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    HomeLayoutContent(
        state = state,
        onRowAction = viewModel::onRowAction,
        onRenameRow = viewModel::rename,
        onNextUpMergedChange = viewModel::setNextUpMerged,
        onLibraryShownChange = viewModel::setLibraryShown,
        onStartLibraryChange = viewModel::setStartLibrary,
        onReset = viewModel::reset,
        onRetry = viewModel::retry,
        modifier = modifier,
    )
}

@Composable
internal fun HomeLayoutContent(
    state: HomeLayoutUiState,
    onRowAction: (String, HomeRowAction) -> Unit,
    onRenameRow: (key: String, name: String) -> Unit,
    onNextUpMergedChange: (Boolean) -> Unit,
    onLibraryShownChange: (String, Boolean) -> Unit,
    onStartLibraryChange: (id: String?) -> Unit,
    onReset: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val focusMemory = rememberFocusMemory()
    // 读不到时焦点要放到“重试”上，按下重试后它又会消失
    RestoreFocusEffect(focusMemory, state::class)
    var editing by remember { mutableStateOf<String?>(null) }
    var renaming by remember { mutableStateOf<HomeRowItem?>(null) }
    val listState = rememberLazyListState()
    val order = (state as? HomeLayoutUiState.Ready)?.rows?.map { it.key }
    var focusAfterRemoval by remember { mutableStateOf<String?>(null) }
    val removalFocus = remember { FocusRequester() }
    LaunchedEffect(order) {
        if (focusAfterRemoval != null) {
            // 移除后面板跟着收起，等这一帧排好版再放焦点
            withFrameNanos { }
            removalFocus.tryRequestFocus()
            focusAfterRemoval = null
            return@LaunchedEffect
        }
        // 移动后列表按原来第一个看得见的行保持位置，移动的那一行可能被挡住：让它完整露出来，
        // 移到最上面时连“首页”标题一起露出来
        val key = editing ?: return@LaunchedEffect
        val index = order?.indexOf(key)?.takeIf { it >= 0 } ?: return@LaunchedEffect
        withFrameNanos { }
        val info = listState.layoutInfo
        val item = info.visibleItemsInfo.firstOrNull { it.key == "row/$key" }
        val fullyVisible = item != null && item.offset >= 0 && item.offset + item.size <= info.viewportEndOffset
        // 列表里第 0 项是“首页”标题，第 index + 1 项是这一行：滚到它的上一项
        if (!fullyVisible || index == 0) listState.animateScrollToItem(index)
    }

    SettingsListPage(
        title = stringResource(R.string.home_layout_title),
        intro = stringResource(R.string.home_layout_intro),
        focusMemory = focusMemory,
        modifier = modifier,
        listModifier = Modifier.focusRestorer(),
        listState = listState,
    ) {
        when (state) {
            HomeLayoutUiState.Loading -> item(key = "loading") {
                Text(
                    text = stringResource(R.string.home_layout_loading),
                    modifier = Modifier.padding(top = 16.dp),
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
            HomeLayoutUiState.Failed -> item(key = "retry") {
                ActionListItem(
                    onClick = onRetry,
                    modifier = Modifier.restorableFocus(focusMemory, key = "retry", isDefault = true),
                    headlineContent = { Text(stringResource(R.string.home_layout_failed)) },
                    supportingContent = { Text(stringResource(R.string.home_layout_retry)) },
                )
            }
            is HomeLayoutUiState.Ready -> readyItems(
                state = state,
                focusMemory = focusMemory,
                onEdit = { editing = it },
                onNextUpMergedChange = onNextUpMergedChange,
                onLibraryShownChange = onLibraryShownChange,
                onStartLibraryChange = onStartLibraryChange,
                onReset = onReset,
                rowModifier = { if (it == focusAfterRemoval) Modifier.focusRequester(removalFocus) else Modifier },
            )
        }
    }

    val ready = state as? HomeLayoutUiState.Ready
    val editingIndex = ready?.rows?.indexOfFirst { it.key == editing } ?: -1
    if (ready != null && editingIndex >= 0) {
        val row = ready.rows[editingIndex]
        ChoicePanel(
            title = rowName(row),
            options = row.actions,
            isSelected = { false },
            label = { actionLabel(it, row.shown) },
            onSelect = {
                // 这一行没了以后，焦点交给顶上它位置的那一行
                if (it == HomeRowAction.REMOVE) {
                    focusAfterRemoval = (ready.rows.getOrNull(editingIndex + 1) ?: ready.rows[editingIndex - 1]).key
                }
                if (it == HomeRowAction.RENAME) {
                    editing = null
                    renaming = row
                } else {
                    onRowAction(row.key, it)
                }
            },
            onDismiss = { editing = null },
            description = joinWithDot(
                listOf(
                    stringResource(R.string.home_layout_position, editingIndex + 1, ready.rows.size),
                    stringResource(if (row.shown) R.string.home_layout_shown else R.string.home_layout_hidden),
                ),
            ),
            // 留着面板可以连续移动；后面不变暗，看得到这一行移到了哪
            closeOnSelect = false,
            dimBehind = false,
            showSelection = false,
        )
    }
    renaming?.let { row ->
        RenameDialog(
            name = row.name.orEmpty(),
            placeholder = row.name.orEmpty(),
            onSave = {
                onRenameRow(row.key, it)
                renaming = null
            },
            onDismiss = { renaming = null },
        )
    }
}

private fun LazyListScope.readyItems(
    state: HomeLayoutUiState.Ready,
    focusMemory: FocusMemory,
    onEdit: (String) -> Unit,
    onNextUpMergedChange: (Boolean) -> Unit,
    onLibraryShownChange: (String, Boolean) -> Unit,
    onStartLibraryChange: (id: String?) -> Unit,
    onReset: () -> Unit,
    rowModifier: (key: String) -> Modifier,
) {
    item(key = "rows-title") { SectionTitle(stringResource(R.string.home_layout_rows)) }
    items(state.rows, key = { "row/" + it.key }) { row ->
        ActionListItem(
            onClick = { onEdit(row.key) },
            modifier = rowModifier(row.key)
                .restorableFocus(focusMemory, key = "row/" + row.key, isDefault = row == state.rows.first()),
            headlineContent = { Text(rowName(row)) },
            trailingContent = {
                Text(stringResource(if (row.shown) R.string.home_layout_shown else R.string.home_layout_hidden))
            },
        )
    }
    item(key = "merge-next-up") {
        SwitchListItem(
            checked = state.nextUpMerged,
            onClick = { onNextUpMergedChange(!state.nextUpMerged) },
            modifier = Modifier.restorableFocus(focusMemory, key = "merge-next-up"),
            headlineContent = { Text(stringResource(R.string.home_layout_merge_next_up)) },
            supportingContent = { Text(stringResource(R.string.home_layout_merge_next_up_detail)) },
        )
    }
    if (state.libraries.isNotEmpty()) {
        item(key = "sidebar-title") { SectionTitle(stringResource(R.string.home_layout_sidebar)) }
        items(state.libraries, key = { "library/" + it.id }) { library ->
            SwitchListItem(
                checked = library.shown,
                onClick = { onLibraryShownChange(library.id, !library.shown) },
                modifier = Modifier.restorableFocus(focusMemory, key = "library/" + library.id),
                headlineContent = { Text(library.name) },
            )
        }
    }
    if (state.libraries.isNotEmpty()) {
        item(key = "start") {
            val home = stringResource(R.string.home_layout_start_home)
            ChoiceSettingRow(
                title = stringResource(R.string.home_layout_start),
                detail = stringResource(R.string.home_layout_start_detail).takeIf { state.startLibraryId != null },
                value = state.libraries.firstOrNull { it.id == state.startLibraryId }?.name ?: home,
                options = listOf(null) + state.libraries,
                isSelected = { it?.id == state.startLibraryId },
                label = { it?.name ?: home },
                onSelect = { onStartLibraryChange(it?.id) },
                modifier = Modifier
                    .padding(top = 16.dp)
                    .restorableFocus(focusMemory, key = "start"),
            )
        }
    }
    item(key = "reset") {
        ActionListItem(
            // 一直可以按：按下后变成不可用的话，焦点会跳走
            onClick = onReset,
            modifier = Modifier
                .padding(top = 16.dp)
                .restorableFocus(focusMemory, key = "reset"),
            headlineContent = { Text(stringResource(R.string.home_layout_reset)) },
            supportingContent = { Text(stringResource(R.string.home_layout_reset_detail)) },
        )
    }
}

@Composable
private fun rowName(row: HomeRowItem): String = when (row.kind) {
    HomeRowKind.CONTINUE_WATCHING -> stringResource(R.string.home_layout_row_continue_watching)
    HomeRowKind.NEXT_UP -> stringResource(R.string.home_layout_row_next_up)
    HomeRowKind.FAVORITES -> stringResource(R.string.home_layout_row_favorites)
    HomeRowKind.SUGGESTIONS -> stringResource(R.string.home_layout_row_suggestions)
    HomeRowKind.LATEST -> stringResource(R.string.home_layout_row_latest, row.name.orEmpty())
    HomeRowKind.CUSTOM -> row.name.orEmpty()
}

@Composable
private fun actionLabel(action: HomeRowAction, shown: Boolean): String = stringResource(
    when (action) {
        HomeRowAction.TOGGLE -> if (shown) R.string.home_layout_action_hide else R.string.home_layout_action_show
        HomeRowAction.MOVE_UP -> R.string.home_layout_action_up
        HomeRowAction.MOVE_DOWN -> R.string.home_layout_action_down
        HomeRowAction.MOVE_TOP -> R.string.home_layout_action_top
        HomeRowAction.MOVE_BOTTOM -> R.string.home_layout_action_bottom
        HomeRowAction.RENAME -> R.string.account_names_rename
        HomeRowAction.REMOVE -> R.string.home_layout_action_remove
    },
)

@Preview(device = "id:tv_1080p")
@Composable
private fun HomeLayoutPreview() {
    KoiTheme {
        HomeLayoutContent(
            state = HomeLayoutUiState.Ready(
                rows = listOf(
                    HomeRowItem("resume", HomeRowKind.CONTINUE_WATCHING),
                    HomeRowItem("next-up", HomeRowKind.NEXT_UP, shown = false),
                    HomeRowItem("favorites", HomeRowKind.FAVORITES),
                    HomeRowItem("latest-1", HomeRowKind.LATEST, "动画"),
                    HomeRowItem("custom-genre-1", HomeRowKind.CUSTOM, "悬疑"),
                ),
                libraries = listOf(
                    SidebarLibraryItem(StartLibrary("1", "动画", BrowseKind.TV_SHOWS), shown = true),
                    SidebarLibraryItem(StartLibrary("2", "电影", BrowseKind.MOVIES), shown = false),
                ),
                accountKey = "s/1",
                defaultKeys = emptyList(),
            ),
            onRowAction = { _, _ -> },
            onRenameRow = { _, _ -> },
            onNextUpMergedChange = {},
            onLibraryShownChange = { _, _ -> },
            onStartLibraryChange = {},
            onReset = {},
            onRetry = {},
        )
    }
}
