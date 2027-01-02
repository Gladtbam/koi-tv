package io.github.gladtbam.koi.feature.detail

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.model.ItemImage
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.PersonDetail
import io.github.gladtbam.koi.core.ui.CardRow
import io.github.gladtbam.koi.core.ui.FocusMemory
import io.github.gladtbam.koi.core.ui.FollowingBackdrop
import io.github.gladtbam.koi.core.ui.LoadErrorMessage
import io.github.gladtbam.koi.core.ui.NetworkImage
import io.github.gladtbam.koi.core.ui.Overview
import io.github.gladtbam.koi.core.ui.OverviewPart
import io.github.gladtbam.koi.core.ui.PosterCard
import io.github.gladtbam.koi.core.ui.PosterHeight
import io.github.gladtbam.koi.core.ui.PosterWidth
import io.github.gladtbam.koi.core.ui.RestoreFocusEffect
import io.github.gladtbam.koi.core.ui.StatusMessage
import io.github.gladtbam.koi.core.ui.ThumbCard
import io.github.gladtbam.koi.core.ui.announced
import io.github.gladtbam.koi.core.ui.focusMemoryContainer
import io.github.gladtbam.koi.core.ui.rememberFocusMemory
import io.github.gladtbam.koi.core.ui.restorableFocus

/** 人物页：头像、生卒、简介，下面按电影、剧集、单集列出他在媒体库里的作品。 */
@Composable
fun PersonScreen(
    personId: String,
    onOpenItem: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: PersonViewModel = hiltViewModel<PersonViewModel, PersonViewModel.Factory>(
        creationCallback = { factory -> factory.create(personId) },
    ),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val focusMemory = rememberFocusMemory()
    Surface(
        modifier = modifier.fillMaxSize().announced((uiState as? PersonUiState.Loaded)?.person?.name)
            .focusMemoryContainer(focusMemory),
    ) {
        when (val state = uiState) {
            PersonUiState.Loading -> StatusMessage(text = stringResource(R.string.detail_loading), loading = true)
            is PersonUiState.Error -> LoadErrorMessage(state.error, viewModel::retry)
            is PersonUiState.Loaded -> {
                // 没有作品时焦点在生平上，排完版知道放不下了它才能获得焦点
                RestoreFocusEffect(focusMemory, state.person.id, beforeRestore = { withFrameNanos { } })
                PersonContent(state, focusMemory, onOpenItem)
            }
        }
    }
}

@Composable
private fun PersonContent(state: PersonUiState.Loaded, focusMemory: FocusMemory, onOpenItem: (String) -> Unit) {
    val listState = rememberLazyListState()
    // 背景跟着焦点所在的作品换，和首页一样
    var focusedBackdrop by remember { mutableStateOf<ItemImage?>(null) }
    val rows = remember(state) {
        listOf(
            WorksRow("movies", R.string.person_movies, state.movies, landscape = false),
            WorksRow("series", R.string.person_series, state.series, landscape = false),
            WorksRow("episodes", R.string.person_episodes, state.episodes, landscape = true),
        ).filter { it.items.isNotEmpty() }
    }
    Box(modifier = Modifier.fillMaxSize()) {
        FollowingBackdrop(focusedBackdrop, dim = BACKDROP_DIM)
        DetailList(listState) {
            item(key = "header") {
                // 没有作品时页面上只有生平能获得焦点
                PersonHeader(state.person, focusMemory, listState, isDefault = rows.isEmpty())
            }
            if (rows.isEmpty()) {
                item(key = "empty") {
                    Text(
                        text = stringResource(R.string.person_no_items),
                        modifier = Modifier.padding(horizontal = KoiDimens.SafeAreaHorizontal, vertical = 24.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            rows.forEachIndexed { rowIndex, row ->
                worksRow(row, rowIndex, listState, focusMemory, onOpenItem) { focusedBackdrop = it }
            }
        }
    }
}

private data class WorksRow(
    val key: String,
    @param:StringRes val title: Int,
    val items: List<MediaItem>,
    val landscape: Boolean,
)

private fun LazyListScope.worksRow(
    row: WorksRow,
    rowIndex: Int,
    listState: LazyListState,
    focusMemory: FocusMemory,
    onOpenItem: (String) -> Unit,
    onBackdrop: (ItemImage?) -> Unit,
) {
    item(key = row.key) {
        // 回到第一行时整页滚回顶部，上面的头像和简介才看得全
        val rowModifier = if (rowIndex == 0) Modifier.scrollToTopOnFocus(listState) else Modifier.showWholeOnFocus()
        CardRow(title = stringResource(row.title), modifier = rowModifier) {
            items(row.items, key = { it.id }) { item ->
                val cardModifier = Modifier
                    .restorableFocus(
                        memory = focusMemory,
                        key = "${row.key}/${item.id}",
                        isDefault = rowIndex == 0 && item == row.items.first(),
                    )
                    .onFocusChanged { if (it.isFocused) onBackdrop(item.backdrop) }
                if (row.landscape) {
                    ThumbCard(item, onClick = { onOpenItem(item.id) }, modifier = cardModifier)
                } else {
                    PosterCard(item, onClick = { onOpenItem(item.id) }, modifier = cardModifier)
                }
            }
        }
    }
}

@Composable
private fun PersonHeader(
    person: PersonDetail,
    focusMemory: FocusMemory,
    listState: LazyListState,
    isDefault: Boolean,
) {
    Row(
        modifier = Modifier.padding(horizontal = KoiDimens.SafeAreaHorizontal),
        horizontalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        Box(
            modifier = Modifier
                .size(PosterWidth, PosterHeight)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            val image = person.image
            if (image != null) {
                NetworkImage(image, Modifier.fillMaxSize())
            } else {
                Text(
                    text = person.name,
                    modifier = Modifier.padding(8.dp),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
        Column(
            modifier = Modifier.fillMaxWidth(INFO_WIDTH_FRACTION),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = person.name,
                style = MaterialTheme.typography.headlineLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            lifeLines(person).forEach { line ->
                Text(
                    line,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            person.overview?.let {
                Overview(
                    text = it,
                    title = person.name,
                    parts = listOf(OverviewPart(null, it)),
                    maxLines = OVERVIEW_LINES,
                    modifier = Modifier
                        .restorableFocus(focusMemory, "overview", isDefault)
                        .scrollToTopOnFocus(listState),
                )
            }
        }
    }
}

/** 出生（日期和地点，有哪个写哪个）和去世各一行。 */
@Composable
private fun lifeLines(person: PersonDetail): List<String> {
    val birthDate = person.birthDate?.let { dateText(it) }
    val place = person.birthPlace
    val born = when {
        birthDate != null && place != null -> stringResource(R.string.person_born_date_place, birthDate, place)
        birthDate != null -> stringResource(R.string.person_born_date, birthDate)
        place != null -> stringResource(R.string.person_born_place, place)
        else -> null
    }
    val died = person.deathDate?.let { dateText(it) }?.let { stringResource(R.string.person_died, it) }
    return listOfNotNull(born, died)
}

/** 简介最多显示的行数，再长的下面的作品就挤出屏幕了。 */
private const val OVERVIEW_LINES = 5

/** 背景图再压暗的程度：上面有头像、简介和一排排卡片，要看得清。 */
internal const val BACKDROP_DIM = 0.55f
