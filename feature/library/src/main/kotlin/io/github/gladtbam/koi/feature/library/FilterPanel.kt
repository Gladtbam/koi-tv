package io.github.gladtbam.koi.feature.library

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.blocksPointer
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.model.BrowseFilter
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.FilterOptions
import io.github.gladtbam.koi.core.model.PlayedFilter
import io.github.gladtbam.koi.core.model.PremiereQuarter
import io.github.gladtbam.koi.core.model.SeriesStatus
import io.github.gladtbam.koi.core.model.TitleFacet
import io.github.gladtbam.koi.core.ui.ActionListItem
import io.github.gladtbam.koi.core.ui.ChoiceSettingRow
import io.github.gladtbam.koi.core.ui.SuspendLongBack
import io.github.gladtbam.koi.core.ui.tryRequestFocus

private val FilterPanelWidth = 400.dp

/**
 * 右侧的筛选面板：每个条件一行，写着当前的选择，按下再从右侧弹出选项。选了马上生效，这个面板不收起，
 * 几个条件可以接着选；返回键收起。媒体库里没有的条件（比如没有标签）不列出来。
 * 焦点留在面板里，不会移到后面的网格上。
 */
@Composable
internal fun FilterPanel(
    kind: BrowseKind,
    filter: BrowseFilter,
    options: FilterOptions?,
    /** 没读到 [options]，可以重试。 */
    failed: Boolean,
    /** 这一页只列某一类时是哪一种，不能再按它筛选。 */
    fixed: TitleFacet.Kind?,
    onRetry: () -> Unit,
    /** 在现在的筛选上改：连按几下时，这里显示的可能还没跟上。 */
    onChange: ((BrowseFilter) -> BrowseFilter) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val firstFocus = remember { FocusRequester() }
    // 到点切换主题时页面重新挂上去，焦点会丢
    LaunchedEffect(KoiTheme.style) {
        withFrameNanos { }
        firstFocus.tryRequestFocus()
    }
    val all = stringResource(R.string.library_filter_all)
    // Android 16 起返回键可能不当作按键发来，只走这里；当作按键时由下面接住
    BackHandler(onBack = onClose)
    SuspendLongBack()

    LazyColumn(
        modifier = modifier
            .fillMaxHeight()
            .width(FilterPanelWidth)
            .background(KoiTheme.colors.sidePanelUndimmed)
            .blocksPointer()
            .onPreviewKeyEvent { event ->
                // 焦点在一组控件里时，Compose 把返回键当作“焦点移出这一组”，外面的 BackHandler 收不到，在这里接住
                if (event.key != Key.Back) return@onPreviewKeyEvent false
                if (event.type == KeyEventType.KeyUp && !event.nativeKeyEvent.isCanceled) onClose()
                true
            }
            .focusProperties { onExit = { cancelFocusChange() } }
            .focusGroup(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = KoiDimens.SafeAreaVertical),
    ) {
        item(key = "title") {
            Text(
                text = stringResource(R.string.library_filter),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp),
            )
        }
        item(key = "played") {
            FilterRow(
                title = stringResource(R.string.library_filter_played),
                options = PlayedFilter.entries,
                selected = filter.played,
                label = { stringResource(it.label(kind)) },
                onSelect = { chosen -> onChange { it.copy(played = chosen) } },
                modifier = Modifier.focusRequester(firstFocus),
            )
        }
        if (kind != BrowseKind.FAVORITES) {
            item(key = "favorites") {
                FilterRow(
                    title = stringResource(R.string.library_filter_favorites),
                    options = listOf(false, true),
                    selected = filter.favoritesOnly,
                    label = { if (it) stringResource(R.string.library_filter_favorites_only) else all },
                    onSelect = { chosen -> onChange { it.copy(favoritesOnly = chosen) } },
                )
            }
        }
        if (kind == BrowseKind.TV_SHOWS) {
            item(key = "status") {
                FilterRow(
                    title = stringResource(R.string.library_filter_status),
                    options = listOf(null) + SeriesStatus.entries,
                    selected = filter.status,
                    label = { status -> status?.let { stringResource(it.label) } ?: all },
                    onSelect = { chosen -> onChange { it.copy(status = chosen) } },
                )
            }
        }
        if (options == null) {
            if (failed) {
                item(key = "retry") {
                    ActionListItem(
                        onClick = {
                            // 重试时这一行会消失，先把焦点移走
                            firstFocus.tryRequestFocus()
                            onRetry()
                        },
                        headlineContent = { Text(stringResource(R.string.library_filter_failed)) },
                        supportingContent = { Text(stringResource(R.string.library_filter_retry)) },
                    )
                }
            } else if (kind.hasFilterOptions) {
                item(key = "loading") {
                    Text(
                        text = stringResource(R.string.library_filter_loading),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }
            return@LazyColumn
        }
        if (options.genres.isNotEmpty() && fixed != TitleFacet.Kind.GENRE) {
            item(key = "genre") {
                AnyOfRow(
                    R.string.library_filter_genre,
                    options.genres.map { it.id },
                    filter.genreIds,
                    label = { options.genreName(it) },
                    onChange = { change -> onChange { it.copy(genreIds = change(it.genreIds)) } },
                )
            }
        }
        if (options.years.isNotEmpty()) {
            item(key = "year") {
                FilterRow(
                    title = stringResource(R.string.library_filter_year),
                    options = listOf(null) + options.years,
                    selected = filter.year,
                    label = { it?.toString() ?: all },
                    onSelect = { year -> onChange { it.withYear(year) } },
                )
            }
            if (kind == BrowseKind.TV_SHOWS && filter.year != null) {
                item(key = "quarter") {
                    FilterRow(
                        title = stringResource(R.string.library_filter_quarter),
                        options = listOf(null) + PremiereQuarter.entries,
                        selected = filter.quarter,
                        label = { quarter -> quarter?.let { stringResource(it.label) } ?: all },
                        onSelect = { chosen -> onChange { it.copy(quarter = chosen) } },
                    )
                }
            }
        }
        if (options.tags.isNotEmpty() && fixed != TitleFacet.Kind.TAG) {
            item(key = "tag") {
                AnyOfRow(
                    R.string.library_filter_tag,
                    options.tags,
                    filter.tags,
                    label = { it },
                    onChange = { change -> onChange { it.copy(tags = change(it.tags)) } },
                )
            }
        }
        if (options.studios.isNotEmpty() && fixed != TitleFacet.Kind.STUDIO) {
            item(key = "studio") {
                AnyOfRow(
                    R.string.library_filter_studio,
                    options.studios.map { it.id },
                    filter.studioIds,
                    label = { options.studioName(it) },
                    onChange = { change -> onChange { it.copy(studioIds = change(it.studioIds)) } },
                )
            }
        }
        if (options.officialRatings.isNotEmpty()) {
            item(key = "rating") {
                FilterRow(
                    title = stringResource(R.string.library_filter_rating),
                    options = listOf(null) + options.officialRatings,
                    selected = filter.officialRating,
                    label = { it ?: all },
                    onSelect = { chosen -> onChange { it.copy(officialRating = chosen) } },
                )
            }
        }
        if (options.supportsSubtitles) {
            item(key = "subtitles") {
                FilterRow(
                    title = stringResource(R.string.library_filter_subtitles),
                    options = listOf(null, true, false),
                    selected = filter.hasSubtitles,
                    label = { subtitles -> subtitles?.let { stringResource(subtitlesLabel(it)) } ?: all },
                    onSelect = { chosen -> onChange { it.copy(hasSubtitles = chosen) } },
                )
            }
        }
        if (options.supports4k) {
            item(key = "4k") {
                FilterRow(
                    title = stringResource(R.string.library_filter_resolution),
                    options = listOf(false, true),
                    selected = filter.only4k,
                    label = { if (it) stringResource(R.string.library_filter_4k_only) else all },
                    onSelect = { chosen -> onChange { it.copy(only4k = chosen) } },
                )
            }
        }
    }
}

@Composable
private fun <T> FilterRow(
    title: String,
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    ChoiceSettingRow(
        title = title,
        value = label(selected),
        options = options,
        isSelected = { it == selected },
        label = label,
        onSelect = onSelect,
        modifier = modifier,
    )
}

/** 可以选几个的条件：第一项是“全部”，选了它就都不选；选一个面板不收起，接着选别的。 */
@Composable
private fun AnyOfRow(
    @StringRes title: Int,
    options: List<String>,
    selected: Set<String>,
    label: (String) -> String?,
    onChange: ((Set<String>) -> Set<String>) -> Unit,
) {
    val all = stringResource(R.string.library_filter_all)
    ChoiceSettingRow(
        title = stringResource(title),
        value = if (selected.isEmpty()) {
            all
        } else {
            chosenNames(selected, label) ?: pluralStringResource(
                R.plurals.library_filter_chosen,
                selected.size,
                selected.size,
            )
        },
        options = listOf(null) + options,
        isSelected = { if (it == null) selected.isEmpty() else it in selected },
        label = { it?.let(label) ?: all },
        onSelect = { id ->
            onChange { chosen ->
                if (id == null) {
                    emptySet()
                } else if (id in chosen) {
                    chosen - id
                } else {
                    chosen + id
                }
            }
        },
        panelDescription = stringResource(R.string.library_filter_any_of),
        closeOnSelect = false,
        multiple = true,
    )
}

/** 选了一两个时写出名字，比如“悬疑/推理”；再多就写有几个，比如“类型（3）”。[title] 是这个条件的名字。 */
@Composable
internal fun anyOfLabel(@StringRes title: Int, selected: Set<String>, label: (String) -> String?): String =
    chosenNames(selected, label) ?: stringResource(
        R.string.library_filter_several,
        stringResource(title),
        selected.size,
    )

/** 选得多、写不下，或者还没读到名字时为 null。 */
private fun chosenNames(selected: Set<String>, label: (String) -> String?): String? =
    selected.mapNotNull(label).takeIf { it.size == selected.size && it.size <= MAX_NAMES }?.joinToString("/")

private const val MAX_NAMES = 2

internal fun FilterOptions.genreName(id: String): String? = genres.firstOrNull { it.id == id }?.name

internal fun FilterOptions.studioName(id: String): String? = studios.firstOrNull { it.id == id }?.name

@get:StringRes
internal val PremiereQuarter.label: Int
    get() = when (this) {
        PremiereQuarter.WINTER -> R.string.library_filter_quarter_winter
        PremiereQuarter.SPRING -> R.string.library_filter_quarter_spring
        PremiereQuarter.SUMMER -> R.string.library_filter_quarter_summer
        PremiereQuarter.AUTUMN -> R.string.library_filter_quarter_autumn
    }

@get:StringRes
internal val SeriesStatus.label: Int
    get() = when (this) {
        SeriesStatus.CONTINUING -> R.string.library_filter_continuing
        SeriesStatus.ENDED -> R.string.library_filter_ended
    }

@StringRes
internal fun subtitlesLabel(hasSubtitles: Boolean): Int =
    if (hasSubtitles) R.string.library_filter_with_subtitles else R.string.library_filter_without_subtitles

/** 看没看过的选项名。剧集看完所有集才算看过，所以剧集库里说“看完”。 */
@StringRes
internal fun PlayedFilter.label(kind: BrowseKind): Int {
    val series = kind == BrowseKind.TV_SHOWS
    return when (this) {
        PlayedFilter.ALL -> R.string.library_filter_all
        PlayedFilter.UNPLAYED -> if (series) R.string.library_filter_unfinished else R.string.library_filter_unplayed
        PlayedFilter.PLAYED -> if (series) R.string.library_filter_finished else R.string.library_filter_played_only
    }
}
