package io.github.gladtbam.koi.feature.library

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.AssistChip
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.FilterChip
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.FacetCount
import io.github.gladtbam.koi.core.model.TitleFacet
import io.github.gladtbam.koi.core.ui.ActionListItem
import io.github.gladtbam.koi.core.ui.ChoicePanel
import io.github.gladtbam.koi.core.ui.FocusMemory
import io.github.gladtbam.koi.core.ui.KeepFocusedInPlace
import io.github.gladtbam.koi.core.ui.R as UiR
import io.github.gladtbam.koi.core.ui.RestoreFocusEffect
import io.github.gladtbam.koi.core.ui.StatusAction
import io.github.gladtbam.koi.core.ui.StatusMessage
import io.github.gladtbam.koi.core.ui.announced
import io.github.gladtbam.koi.core.ui.focusMemoryContainer
import io.github.gladtbam.koi.core.ui.joinWithDot
import io.github.gladtbam.koi.core.ui.loadErrorMessage
import io.github.gladtbam.koi.core.ui.refocusWhenGone
import io.github.gladtbam.koi.core.ui.rememberFocusMemory
import io.github.gladtbam.koi.core.ui.restorableFocus
import io.github.gladtbam.koi.core.ui.returnFocusToLast
import io.github.gladtbam.koi.core.ui.tryRequestFocus
import java.text.Collator

/** 一格的最小宽度：1080p 电视上（约 960dp 宽）一行 4 格。 */
private val CellMinWidth = 190.dp

/** 类型和制作公司总览：媒体库 [libraryName] 里的每一类和它有多少部，按下列出这一类。 */
@Composable
fun FacetsScreen(
    libraryId: String,
    libraryName: String,
    kind: BrowseKind,
    onOpenFacet: (TitleFacet) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: FacetsViewModel = hiltViewModel<FacetsViewModel, FacetsViewModel.Factory>(
        creationCallback = { factory -> factory.create(libraryId, kind) },
    ),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    FacetsContent(uiState, libraryName, viewModel::retry, onOpenFacet, modifier)
}

@Composable
internal fun FacetsContent(
    uiState: FacetsUiState,
    libraryName: String,
    onRetry: () -> Unit,
    onOpenFacet: (TitleFacet) -> Unit,
    modifier: Modifier = Modifier,
) {
    val focusMemory = rememberFocusMemory()
    var shown by rememberSaveable { mutableStateOf(TitleFacet.Kind.GENRE) }
    var sort by rememberSaveable { mutableStateOf(FacetSort.COUNT) }
    val title = stringResource(R.string.library_facets_title)
    Surface(modifier = modifier.fillMaxSize().announced(title)) {
        Column(modifier = Modifier.fillMaxSize().focusMemoryContainer(focusMemory)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = KoiDimens.SafeAreaHorizontal)
                    .padding(top = KoiDimens.SafeAreaVertical, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        title,
                        style = MaterialTheme.typography.headlineMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = libraryName,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                // 读完才有按钮：正在读时页面上只有它们能拿焦点，会一直停在上面
                if (uiState is FacetsUiState.Loaded) {
                    FacetsControls(uiState, shown, sort, focusMemory, onShow = { shown = it }, onSort = { sort = it })
                }
            }
            when (uiState) {
                FacetsUiState.Loading -> StatusMessage(text = stringResource(R.string.library_loading), loading = true)
                is FacetsUiState.Error -> StatusMessage(
                    text = stringResource(uiState.error.loadErrorMessage()),
                    primaryAction = StatusAction(stringResource(UiR.string.ui_retry), onRetry),
                )
                is FacetsUiState.Loaded -> {
                    val facets = uiState.of(shown)
                    // 每种排法各记各的滚动位置：换了从头开始，从列表页返回时回到原来的位置
                    key(shown, sort) {
                        if (facets.isEmpty()) {
                            RestoreFocusEffect(focusMemory, Unit)
                            StatusMessage(text = stringResource(R.string.library_empty))
                        } else {
                            FacetGrid(facets, sort, focusMemory, onOpenFacet)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun FacetsControls(
    facets: FacetsUiState.Loaded,
    shown: TitleFacet.Kind,
    sort: FacetSort,
    focusMemory: FocusMemory,
    onShow: (TitleFacet.Kind) -> Unit,
    onSort: (FacetSort) -> Unit,
) {
    var sortOpen by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier.focusRestorer().focusGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (kind in listOf(TitleFacet.Kind.GENRE, TitleFacet.Kind.STUDIO)) {
            val label = if (kind == TitleFacet.Kind.GENRE) {
                R.string.library_facets_genres
            } else {
                R.string.library_facets_studios
            }
            FilterChip(
                selected = kind == shown,
                onClick = { onShow(kind) },
                modifier = Modifier.restorableFocus(
                    focusMemory,
                    "kind/$kind",
                    isDefault = kind == shown && facets.of(kind).isEmpty(),
                ),
            ) { Text(joinWithDot(listOf(stringResource(label), facets.of(kind).size.toString()))) }
        }
        AssistChip(
            onClick = { sortOpen = true },
            modifier = Modifier.restorableFocus(focusMemory, "sort"),
        ) { Text(stringResource(R.string.library_sort_by, stringResource(sort.label))) }
    }
    if (sortOpen) {
        ChoicePanel(
            title = stringResource(R.string.library_sort),
            options = FacetSort.entries,
            isSelected = { it == sort },
            label = { stringResource(it.label) },
            onSelect = onSort,
            onDismiss = { sortOpen = false },
        )
    }
}

private val FacetSort.label: Int
    get() = when (this) {
        FacetSort.COUNT -> R.string.library_facets_sort_count
        FacetSort.NAME -> R.string.library_sort_name
    }

@Composable
private fun FacetGrid(
    facets: List<FacetCount>,
    sort: FacetSort,
    focusMemory: FocusMemory,
    onOpenFacet: (TitleFacet) -> Unit,
) {
    val locale = LocalConfiguration.current.locales[0]
    val sorted = remember(facets, sort, locale) { facets.sortedFor(sort, Collator.getInstance(locale)) }
    val keys = remember(sorted) { sorted.map { it.key } }
    val gridState = rememberLazyGridState()
    var focusedKey by remember { mutableStateOf<String?>(null) }
    var focusedIndex by remember { mutableIntStateOf(0) }
    val lastKey = rememberSaveable { mutableStateOf<String?>(null) }
    val gridFocus = remember { FocusRequester() }
    suspend fun show(key: String) {
        val index = keys.indexOf(key)
        if (index >= 0 && gridState.layoutInfo.visibleItemsInfo.none { it.index == index }) {
            gridState.scrollToItem(index)
        }
    }
    KeepFocusedInPlace(gridState, keys) { focusedKey }
    RestoreFocusEffect(
        memory = focusMemory,
        key = Unit,
        // 记住的那一类没有了，第一类又滚出了屏幕：放到屏幕上的第一类
        onNotRestored = { gridFocus.tryRequestFocus() },
        beforeRestore = { focusMemory.restoreKey?.let { show(it) } },
    )
    LazyVerticalGrid(
        columns = GridCells.Adaptive(CellMinWidth),
        state = gridState,
        modifier = Modifier
            .fillMaxSize()
            .focusRequester(gridFocus)
            // 在后台刷新后焦点所在的那一类没有了：放到现在这个位置上的那一类
            .refocusWhenGone(
                memory = focusMemory,
                replacement = { gone ->
                    // 移到上面的按钮上时也会问，那不是没有了
                    if (gone in keys || !gone.startsWith(FACET_PREFIX)) {
                        null
                    } else {
                        keys.getOrNull(focusedIndex.coerceAtMost(keys.lastIndex))
                    }
                },
                scrollTo = { next ->
                    lastKey.value = next
                    show(next)
                },
            )
            .returnFocusToLast(lastKey),
        contentPadding = PaddingValues(
            start = KoiDimens.SafeAreaHorizontal - RowInset,
            end = KoiDimens.SafeAreaHorizontal - RowInset,
            top = 8.dp,
            bottom = KoiDimens.SafeAreaVertical,
        ),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        itemsIndexed(sorted, key = { _, it -> it.key }) { index, facet ->
            ActionListItem(
                onClick = { onOpenFacet(facet.facet) },
                headlineContent = { Text(facet.facet.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                supportingContent = {
                    Text(pluralStringResource(R.plurals.library_facets_count, facet.count, facet.count))
                },
                modifier = Modifier
                    .restorableFocus(focusMemory, facet.key, isDefault = index == 0)
                    .onFocusChanged {
                        if (it.isFocused) {
                            focusedKey = facet.key
                            focusedIndex = index
                        }
                    },
            )
        }
    }
}

private const val FACET_PREFIX = "facet/"
private val FacetCount.key: String get() = "$FACET_PREFIX${facet.kind}/${facet.id}"

@Preview(device = "id:tv_1080p")
@Composable
private fun FacetsPreview() {
    KoiTheme {
        FacetsContent(
            uiState = FacetsUiState.Loaded(
                genres = (1..18).map { FacetCount(TitleFacet(TitleFacet.Kind.GENRE, "$it", "类型 $it"), 200 - it * 7) },
                studios = emptyList(),
            ),
            libraryName = "动画",
            onRetry = {},
            onOpenFacet = {},
        )
    }
}
