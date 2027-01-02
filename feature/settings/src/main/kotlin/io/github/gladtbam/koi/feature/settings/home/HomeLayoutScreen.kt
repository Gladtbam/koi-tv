package io.github.gladtbam.koi.feature.settings.home

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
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
import io.github.gladtbam.koi.core.data.SidebarKeys
import io.github.gladtbam.koi.core.data.StartLibrary
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.ui.ActionListItem
import io.github.gladtbam.koi.core.ui.ChoiceSettingRow
import io.github.gladtbam.koi.core.ui.FocusMemory
import io.github.gladtbam.koi.core.ui.RestoreFocusEffect
import io.github.gladtbam.koi.core.ui.SettingsListPage
import io.github.gladtbam.koi.core.ui.SwitchListItem
import io.github.gladtbam.koi.core.ui.joinWithDot
import io.github.gladtbam.koi.core.ui.rememberFocusMemory
import io.github.gladtbam.koi.core.ui.restorableFocus
import io.github.gladtbam.koi.core.ui.tryRequestFocus
import io.github.gladtbam.koi.feature.settings.R
import io.github.gladtbam.koi.feature.settings.SectionTitle
import io.github.gladtbam.koi.feature.settings.arrange.RowAction
import io.github.gladtbam.koi.feature.settings.arrange.reveal

/**
 * 设置里的“首页和侧栏”：按下首页的一行，从右侧选显示或不显示、上下移动；面板不收起，可以连续移动。
 * 侧栏的各项也一样，见 [sidebarItems]。
 */
@Composable
fun HomeLayoutScreen(
    modifier: Modifier = Modifier,
    viewModel: HomeLayoutViewModel = hiltViewModel(),
    droppedSeries: DroppedSeriesViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val dropped by droppedSeries.series.collectAsStateWithLifecycle()
    HomeLayoutContent(
        state = state,
        onRowAction = viewModel::onRowAction,
        onRenameRow = viewModel::rename,
        onNextUpMergedChange = viewModel::setNextUpMerged,
        onNextUpMonthsChange = viewModel::setNextUpMonths,
        onSidebarAction = viewModel::onSidebarAction,
        onStartLibraryChange = viewModel::setStartLibrary,
        onReset = viewModel::reset,
        onRetry = {
            viewModel.retry()
            droppedSeries.retry()
        },
        modifier = modifier,
        dropped = dropped,
        onRestoreSeries = droppedSeries::restore,
    )
}

@Composable
internal fun HomeLayoutContent(
    state: HomeLayoutUiState,
    onRowAction: (String, RowAction) -> Unit,
    onRenameRow: (key: String, name: String) -> Unit,
    onNextUpMergedChange: (Boolean) -> Unit,
    onNextUpMonthsChange: (Int) -> Unit,
    onSidebarAction: (String, RowAction) -> Unit,
    onStartLibraryChange: (id: String?) -> Unit,
    onReset: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    /** 从“接下来”移出的剧。 */
    dropped: List<MediaItem> = emptyList(),
    onRestoreSeries: (id: String) -> Unit = {},
) {
    val focusMemory = rememberFocusMemory()
    // 读不到时焦点要放到“重试”上，按下重试后它又会消失
    RestoreFocusEffect(focusMemory, state::class)
    var editing by remember { mutableStateOf<String?>(null) }
    var editingSidebar by remember { mutableStateOf<String?>(null) }
    // 全部重新列出以后这一行还在：焦点在它上面
    var everDropped by rememberSaveable { mutableStateOf(false) }
    if (dropped.isNotEmpty()) SideEffect { everDropped = true }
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
        val key = editing ?: return@LaunchedEffect
        val index = order?.indexOf(key)?.takeIf { it >= 0 } ?: return@LaunchedEffect
        // 列表里第 0 项是“首页”标题，第 index + 1 项是这一行
        listState.reveal("row/$key", above = index, isFirst = index == 0)
    }

    val hasDropped = everDropped || dropped.isNotEmpty()
    KeepSidebarItemVisible(listState, state as? HomeLayoutUiState.Ready, editingSidebar, hasDropped)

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
                onNextUpMonthsChange = onNextUpMonthsChange,
                onEditSidebar = { editingSidebar = it },
                onStartLibraryChange = onStartLibraryChange,
                onReset = onReset,
                rowModifier = { if (it == focusAfterRemoval) Modifier.focusRequester(removalFocus) else Modifier },
                droppedRow = {
                    if (hasDropped) {
                        item(key = "dropped") {
                            DroppedSeriesRow(
                                dropped,
                                onRestoreSeries,
                                Modifier.restorableFocus(focusMemory, key = "dropped"),
                            )
                        }
                    }
                },
            )
        }
    }

    (state as? HomeLayoutUiState.Ready)?.let { ready ->
        HomeRowPanel(
            rows = ready.rows,
            editing = editing,
            onAction = onRowAction,
            onRename = onRenameRow,
            // 这一行没了以后，焦点交给顶上它位置的那一行
            onRemoving = { focusAfterRemoval = it },
            onClose = { editing = null },
        )
        SidebarPanel(ready.sidebar, editingSidebar, onSidebarAction, onClose = { editingSidebar = null })
    }
}

private fun LazyListScope.readyItems(
    state: HomeLayoutUiState.Ready,
    focusMemory: FocusMemory,
    onEdit: (String) -> Unit,
    onNextUpMergedChange: (Boolean) -> Unit,
    onNextUpMonthsChange: (Int) -> Unit,
    onEditSidebar: (String) -> Unit,
    onStartLibraryChange: (id: String?) -> Unit,
    onReset: () -> Unit,
    rowModifier: (key: String) -> Modifier,
    droppedRow: LazyListScope.() -> Unit,
) {
    item(key = "rows-title") { SectionTitle(stringResource(R.string.home_layout_rows)) }
    items(state.rows, key = { "row/" + it.key }) { row ->
        ActionListItem(
            onClick = { onEdit(row.key) },
            modifier = rowModifier(row.key)
                .restorableFocus(focusMemory, key = "row/" + row.key, isDefault = row == state.rows.first()),
            headlineContent = { Text(rowName(row)) },
            trailingContent = {
                val shown = stringResource(if (row.shown) R.string.home_layout_shown else R.string.home_layout_hidden)
                val pictures = stringResource(R.string.home_layout_landscape).takeIf { row.landscape == true }
                Text(joinWithDot(listOfNotNull(shown, pictures)))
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
    item(key = "next-up-months") {
        NextUpMonthsRow(
            state.nextUpMonths,
            onNextUpMonthsChange,
            Modifier.restorableFocus(focusMemory, key = "next-up-months"),
        )
    }
    droppedRow()
    sidebarItems(state.sidebar, focusMemory, onEditSidebar)
    if (state.startLibraries.isNotEmpty()) {
        item(key = "start") {
            val home = stringResource(R.string.home_layout_start_home)
            ChoiceSettingRow(
                title = stringResource(R.string.home_layout_start),
                detail = stringResource(R.string.home_layout_start_detail).takeIf { state.startLibraryId != null },
                value = state.startLibraries.firstOrNull { it.id == state.startLibraryId }?.name ?: home,
                options = listOf(null) + state.startLibraries,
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
                sidebar = listOf(
                    SidebarItem(SidebarKeys.HOME),
                    SidebarItem("library/1", library = StartLibrary("1", "动画", BrowseKind.TV_SHOWS)),
                    SidebarItem("library/2", shown = false, StartLibrary("2", "电影", BrowseKind.MOVIES)),
                ),
                accountKey = "s/1",
                defaultKeys = emptyList(),
            ),
            onRowAction = { _, _ -> },
            onRenameRow = { _, _ -> },
            onNextUpMergedChange = {},
            onNextUpMonthsChange = {},
            onSidebarAction = { _, _ -> },
            onStartLibraryChange = {},
            onReset = {},
            onRetry = {},
        )
    }
}
