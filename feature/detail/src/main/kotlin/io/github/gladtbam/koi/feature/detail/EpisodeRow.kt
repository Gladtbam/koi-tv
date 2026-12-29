package io.github.gladtbam.koi.feature.detail

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.AssistChip
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.FilterChip
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.ui.EpisodeCard
import io.github.gladtbam.koi.core.ui.FocusMemory
import io.github.gladtbam.koi.core.ui.FocusRestoringRow
import io.github.gladtbam.koi.core.ui.KeepFocusedInPlace
import io.github.gladtbam.koi.core.ui.MissingEpisodeCard
import io.github.gladtbam.koi.core.ui.NumberDialog
import io.github.gladtbam.koi.core.ui.NumberPadConfirm
import io.github.gladtbam.koi.core.ui.R as UiR
import io.github.gladtbam.koi.core.ui.digitOf
import io.github.gladtbam.koi.core.ui.refocusWhenGone
import io.github.gladtbam.koi.core.ui.restorableFocus
import io.github.gladtbam.koi.core.ui.spokenAs
import io.github.gladtbam.koi.core.ui.spokenNow
import io.github.gladtbam.koi.core.ui.tryRequestFocus
import java.time.LocalDate

/**
 * 一季的单集，打开时停在要接着看的那一集（[targetId]）。集数多时上面多一行集数区间，按下就跳过去；
 * 也可以输入集数，遥控器有数字键时在这两行上直接按。
 *
 * [entries] 里没有文件的集变暗，按下只提示没有文件，也没有卡片菜单。
 */
@Composable
internal fun EpisodeRow(
    entries: List<EpisodeEntry>,
    targetId: String?,
    focusMemory: FocusMemory,
    defaultFocusFirst: Boolean,
    onOpenItem: (String) -> Unit,
    onItemMenu: (MediaItem) -> Unit,
    /** 焦点移到某一集上时是这一集，移出单集那一排时是 null。 */
    onEpisodeFocused: (MediaItem?) -> Unit,
) {
    val episodes = remember(entries) { entries.map { it.item } }
    val ranges = remember(entries) { EpisodeRanges(entries) }
    val today = remember(entries) { LocalDate.now() }
    val context = LocalContext.current
    val noFileText = stringResource(R.string.detail_episode_no_file)
    val start = remember { episodes.indexOfFirst { it.id == targetId } }
    val rowState = rememberLazyListState(initialFirstVisibleItemIndex = start.coerceAtLeast(0))
    val lastFocused = rememberSaveable { mutableStateOf(episodes.getOrNull(start)?.let(::focusKey)) }
    // 正在看的位置，决定哪个区间亮着
    var current by rememberSaveable { mutableIntStateOf(start.coerceAtLeast(0)) }
    var currentId by rememberSaveable { mutableStateOf(episodes.getOrNull(start)?.id) }
    // 焦点在单集那一排时是哪一集
    var focusedId by remember { mutableStateOf<String?>(null) }
    var jumpTo by remember { mutableStateOf<String?>(null) }
    val jumpFocus = remember { FocusRequester() }
    var typing by rememberSaveable { mutableStateOf<String?>(null) }

    fun jump(index: Int) {
        current = index
        currentId = episodes[index].id
        jumpTo = currentId
        // 焦点进到这一排时按它放，不改的话会回到上次停留的那一集
        lastFocused.value = focusKey(episodes[index])
    }

    // 缺失的集晚一点才读到，补在中间：正在看的那一集不挪地方。它被删掉了时留着原来的位置，见下面的 refocusWhenGone
    KeepFocusedInPlace(rowState, keys = remember(episodes) { episodes.map { it.id } }) { focusedId }
    LaunchedEffect(episodes) {
        val index = episodes.indexOfFirst { it.id == currentId }
        if (index >= 0) current = index
    }

    LaunchedEffect(jumpTo) {
        val index = episodes.indexOfFirst { it.id == jumpTo }
        if (index < 0) return@LaunchedEffect
        rowState.scrollToItem(index)
        // 等那一集排好版，输入集数的对话框也关掉了
        withFrameNanos { }
        withFrameNanos { }
        jumpFocus.tryRequestFocus()
        jumpTo = null
    }

    Column(
        modifier = Modifier
            .showWholeOnFocus()
            .onPreviewKeyEvent { event ->
                val digit = digitOf(event.nativeKeyEvent.keyCode)
                if (digit == null || ranges.ranges.isEmpty()) return@onPreviewKeyEvent false
                if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) typing = "$digit"
                true
            },
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (ranges.ranges.isNotEmpty()) {
            val selected by remember(ranges) { derivedStateOf { ranges.rangeAt(current) } }
            EpisodeRangeRow(
                ranges.ranges,
                selected,
                focusMemory,
                onSelect = { jump(it.firstIndex) },
                onType = { typing = "" },
            )
        }
        FocusRestoringRow(
            modifier = Modifier
                .onFocusChanged {
                    if (!it.hasFocus) {
                        focusedId = null
                        onEpisodeFocused(null)
                    }
                }
                // 焦点所在的那一集刚从服务器删掉，放到顶上来的那一集
                .refocusWhenGone(
                    memory = focusMemory,
                    replacement = { gone ->
                        val removed = gone == lastFocused.value && episodes.none { focusKey(it) == gone }
                        if (removed) focusKey(episodes[current.coerceAtMost(episodes.lastIndex)]) else null
                    },
                    scrollTo = { key ->
                        lastFocused.value = key
                        val index = episodes.indexOfFirst { focusKey(it) == key }
                        if (rowState.layoutInfo.visibleItemsInfo.none { it.index == index }) {
                            rowState.scrollToItem(index)
                        }
                    },
                ),
            state = rowState,
            lastFocused = lastFocused,
        ) {
            itemsIndexed(entries, key = { _, it -> it.item.id }) { index, (episode, missing) ->
                val modifier = Modifier
                    .then(if (episode.id == jumpTo) Modifier.focusRequester(jumpFocus) else Modifier)
                    .restorableFocus(
                        memory = focusMemory,
                        key = focusKey(episode),
                        isDefault = defaultFocusFirst && index == 0,
                    )
                    .onFocusChanged {
                        if (it.isFocused) {
                            current = index
                            currentId = episode.id
                            focusedId = episode.id
                            onEpisodeFocused(episode)
                        }
                    }
                if (missing == null) {
                    EpisodeCard(
                        item = episode,
                        onClick = { onOpenItem(episode.id) },
                        onLongClick = { onItemMenu(episode) },
                        modifier = modifier,
                    )
                } else {
                    MissingEpisodeCard(
                        item = episode,
                        // 还没播出的写哪天播，播过的只写缺失
                        airDate = missing.airDate?.takeIf { missing.isUnaired(today) }?.let { dateText(it) },
                        onClick = { Toast.makeText(context, noFileText, Toast.LENGTH_SHORT).show() },
                        modifier = modifier,
                    )
                }
            }
        }
    }
    // 输入时这一季的单集变少了（服务器上删了几集），不再分段，也就不用按集数找了。以后又分段时不能自己弹出来
    if (ranges.ranges.isEmpty()) typing = null
    typing?.let { initial ->
        EpisodeNumberDialog(
            ranges = ranges,
            initial = initial,
            onJump = {
                typing = null
                jump(it)
            },
            onDismiss = { typing = null },
        )
    }
}

private fun focusKey(episode: MediaItem) = "episode/${episode.id}"

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun EpisodeRangeRow(
    ranges: List<EpisodeRange>,
    selected: EpisodeRange?,
    focusMemory: FocusMemory,
    onSelect: (EpisodeRange) -> Unit,
    onType: () -> Unit,
) {
    fun key(range: EpisodeRange) = "episodeRange/${range.first}"
    val state = rememberLazyListState()
    // 从上面或下面移过来时，焦点先到正在看的那一段
    val lastFocused = rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(selected) {
        if (selected == null) return@LaunchedEffect
        lastFocused.value = key(selected)
        val index = ranges.indexOf(selected) + 1
        if (state.layoutInfo.visibleItemsInfo.none { it.index == index }) state.scrollToItem(index)
    }
    FocusRestoringRow(
        contentPadding = PaddingValues(horizontal = KoiDimens.SafeAreaHorizontal),
        spacing = 12.dp,
        state = state,
        lastFocused = lastFocused,
    ) {
        item(key = "type") {
            AssistChip(
                onClick = onType,
                modifier = Modifier.restorableFocus(focusMemory, "episodeNumber"),
            ) { Text(stringResource(R.string.detail_episode_number)) }
        }
        items(ranges, key = { it.first }) { range ->
            val single = range.first == range.last
            FilterChip(
                selected = range == selected,
                onClick = { onSelect(range) },
                modifier = Modifier
                    .restorableFocus(focusMemory, key(range))
                    .spokenAs(
                        if (single) {
                            stringResource(UiR.string.ui_episode_number, range.first)
                        } else {
                            stringResource(R.string.detail_episode_range, range.first, range.last)
                        },
                    ),
            ) { Text(if (single) "${range.first}" else "${range.first}–${range.last}") }
        }
    }
}

/** 输入集数。[initial] 是用遥控器数字键打开时已经按下的那个数字。没有这一集时提示，不关闭。 */
@Composable
private fun EpisodeNumberDialog(ranges: EpisodeRanges, initial: String, onJump: (Int) -> Unit, onDismiss: () -> Unit) {
    var typed by rememberSaveable { mutableStateOf(initial) }
    var rejected by remember { mutableStateOf(false) }
    val confirmFocus = remember { FocusRequester() }

    fun type(value: String) {
        // 开头的 0 没有用；只输了 0 时留着，有的剧有第 0 集
        typed = value.trimStart('0').ifEmpty { value.takeLast(1) }
        rejected = false
    }

    NumberDialog(
        title = stringResource(R.string.detail_episode_number),
        note = if (rejected) {
            stringResource(R.string.detail_episode_missing, typed.toInt())
        } else {
            stringResource(R.string.detail_episode_range, ranges.first, ranges.last)
        },
        isError = rejected,
        onDigit = {
            when {
                // 提示没有这一集以后再按数字，重新开始输入
                rejected -> type("$it")
                typed.length < ranges.maxDigits -> type(typed + it)
            }
        },
        onDelete = { type(typed.dropLast(1)) },
        onDismiss = onDismiss,
        confirm = NumberPadConfirm(stringResource(R.string.detail_episode_go), confirmFocus) {
            val number = typed.toIntOrNull() ?: return@NumberPadConfirm
            val index = ranges.indexOf(number)
            if (index == null) rejected = true else onJump(index)
        },
        startAtConfirm = initial.isNotEmpty(),
    ) {
        Text(
            text = typed.ifEmpty { "–" },
            modifier = Modifier.spokenNow(typed.ifEmpty { null }),
            style = MaterialTheme.typography.displaySmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}
