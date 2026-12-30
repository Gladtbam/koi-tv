package io.github.gladtbam.koi.feature.player

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.model.Chapter
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.TrickplayInfo
import io.github.gladtbam.koi.core.ui.EpisodeCard
import io.github.gladtbam.koi.core.ui.NetworkImage
import io.github.gladtbam.koi.core.ui.ThumbHeight
import io.github.gladtbam.koi.core.ui.ThumbWidth
import io.github.gladtbam.koi.core.ui.WatchProgressBar
import io.github.gladtbam.koi.core.ui.belowCardBorder
import io.github.gladtbam.koi.core.ui.cardFocusBorder
import io.github.gladtbam.koi.core.ui.loopItem
import io.github.gladtbam.koi.core.ui.loopsAround
import io.github.gladtbam.koi.core.ui.notSpoken
import io.github.gladtbam.koi.core.ui.positionText
import io.github.gladtbam.koi.core.ui.spokenAs
import io.github.gladtbam.koi.core.ui.spokenList
import io.github.gladtbam.koi.core.ui.spokenTime
import io.github.gladtbam.koi.core.ui.tryRequestFocus

/** 控制栏下方按下键进入的几排，从上到下。 */
internal enum class OsdRow { CHAPTERS, EPISODES }

private val CardRadius = 8.dp
private val CardShape = RoundedCornerShape(CardRadius)
private val CardGap = 16.dp

/** 一排的列表位置和“当前那一项”的焦点。进入这一排时滚到当前项，把焦点给它。 */
@Stable
internal class OsdRowFocus(private val current: Int) {
    val listState = LazyListState(firstVisibleItemIndex = firstVisible())
    val currentFocus = FocusRequester()

    suspend fun enter() {
        listState.scrollToItem(firstVisible())
        // 等一帧，让滚过来的那一项挂上焦点请求器
        withFrameNanos { }
        currentFocus.tryRequestFocus()
    }

    /** 当前项的前一项排在最左边，当前项一定排在屏幕上。 */
    private fun firstVisible() = (current - 1).coerceAtLeast(0)
}

/**
 * 控制栏下方的几排，和 Emby 安卓电视版一样：在按钮那一排按下键，控制栏往上移，露出章节；
 * 再按下键是本季剧集。上键回到上一排或按钮。焦点只在当前这一排里左右移动，到两头不动。
 * [onRowBottom] 报告每一排的下边在这一块里的位置，控制栏据此决定往上移多少。
 */
@Composable
internal fun OsdRows(
    rows: List<OsdRow>,
    focus: Map<OsdRow, OsdRowFocus>,
    chapters: List<Chapter>,
    currentChapter: Int,
    positionMillis: Long,
    durationMillis: Long?,
    trickplay: TrickplayInfo?,
    loadThumbnail: suspend (Int) -> ImageBitmap?,
    episodes: List<MediaItem>,
    currentEpisodeId: String,
    onMove: (OsdRow?) -> Unit,
    onRowBottom: (OsdRow, Int) -> Unit,
    onSelectChapter: (Chapter) -> Unit,
    onSelectEpisode: (MediaItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        // 接着控制栏底部渐隐最暗的那一截，上移时看不出接缝
        modifier = modifier
            .fillMaxWidth()
            .background(KoiTheme.colors.playerScrim.copy(alpha = EDGE_ALPHA)),
    ) {
        rows.forEachIndexed { index, row ->
            val rowFocus = focus[row] ?: return@forEachIndexed
            RowSection(
                title = stringResource(
                    when (row) {
                        OsdRow.CHAPTERS -> R.string.player_chapters
                        OsdRow.EPISODES -> R.string.player_season_episodes
                    },
                ),
                listState = rowFocus.listState,
                onUp = { onMove(rows.getOrNull(index - 1)) },
                onDown = { rows.getOrNull(index + 1)?.let(onMove) },
                modifier = Modifier.onGloballyPositioned {
                    onRowBottom(row, (it.positionInParent().y + it.size.height).toInt())
                },
            ) {
                when (row) {
                    OsdRow.CHAPTERS -> chapterItems(
                        chapters = chapters,
                        current = currentChapter,
                        positionMillis = positionMillis,
                        durationMillis = durationMillis,
                        trickplay = trickplay,
                        loadThumbnail = loadThumbnail,
                        currentFocus = rowFocus.currentFocus,
                        onSelect = onSelectChapter,
                    )
                    OsdRow.EPISODES -> episodeItems(
                        episodes = episodes,
                        currentId = currentEpisodeId,
                        currentFocus = rowFocus.currentFocus,
                        onSelect = onSelectEpisode,
                    )
                }
            }
        }
    }
}

@Composable
private fun RowSection(
    title: String,
    listState: LazyListState,
    onUp: () -> Unit,
    onDown: () -> Unit,
    modifier: Modifier = Modifier,
    content: LazyListScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = KoiDimens.SafeAreaVertical)
            // 上下键在排与排之间换，由控制栏决定焦点给谁、往上移多少
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (event.key) {
                    Key.DirectionUp -> {
                        onUp()
                        true
                    }
                    Key.DirectionDown -> {
                        onDown()
                        true
                    }
                    else -> false
                }
            },
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = KoiDimens.SafeAreaHorizontal),
        )
        LazyRow(
            modifier = Modifier.loopsAround(listState),
            state = listState,
            contentPadding = PaddingValues(horizontal = KoiDimens.SafeAreaHorizontal),
            horizontalArrangement = Arrangement.spacedBy(CardGap),
            content = content,
        )
    }
}

/** 第一项按左键、最后一项按右键时绕到另一头，见 [loopsAround]；只有一项时焦点不动，不跑到画面上别的地方。 */
private fun Modifier.stayInRow(index: Int, count: Int): Modifier = loopItem().focusProperties {
    if (index == 0) left = FocusRequester.Cancel
    if (index == count - 1) right = FocusRequester.Cancel
}

private fun LazyListScope.chapterItems(
    chapters: List<Chapter>,
    current: Int,
    positionMillis: Long,
    durationMillis: Long?,
    trickplay: TrickplayInfo?,
    loadThumbnail: suspend (Int) -> ImageBitmap?,
    currentFocus: FocusRequester,
    onSelect: (Chapter) -> Unit,
) {
    itemsIndexed(chapters, key = { _, chapter -> chapter.startMillis }) { index, chapter ->
        // 正在播的那一章底部有进度条，显示播到了这一章的哪里
        val end = chapters.getOrNull(index + 1)?.startMillis ?: durationMillis
        val progress = if (index == current && end != null && end > chapter.startMillis) {
            ((positionMillis - chapter.startMillis).toFloat() / (end - chapter.startMillis)).coerceIn(0f, 1f)
        } else {
            null
        }
        ChapterCard(
            chapter = chapter,
            number = index + 1,
            progress = progress,
            trickplay = trickplay,
            loadThumbnail = loadThumbnail,
            onClick = { onSelect(chapter) },
            modifier = Modifier
                .stayInRow(index, chapters.size)
                .then(if (index == current) Modifier.focusRequester(currentFocus) else Modifier),
        )
    }
}

private fun LazyListScope.episodeItems(
    episodes: List<MediaItem>,
    currentId: String,
    currentFocus: FocusRequester,
    onSelect: (MediaItem) -> Unit,
) {
    itemsIndexed(episodes, key = { _, episode -> episode.id }) { index, episode ->
        val isCurrent = episode.id == currentId
        val nowPlaying = stringResource(R.string.player_now_playing)
        Box {
            EpisodeCard(
                item = episode,
                onClick = { onSelect(episode) },
                modifier = Modifier
                    .stayInRow(index, episodes.size)
                    .then(if (isCurrent) Modifier.semantics { stateDescription = nowPlaying } else Modifier)
                    .then(if (isCurrent) Modifier.focusRequester(currentFocus) else Modifier),
            )
            if (isCurrent) {
                Text(
                    text = nowPlaying,
                    modifier = Modifier
                        .notSpoken()
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                        .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(50))
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onPrimary,
                )
            }
        }
    }
}

/** 章节卡片：图片、名字和开始时间，大小和单集卡片一样。 */
@Composable
private fun ChapterCard(
    chapter: Chapter,
    number: Int,
    progress: Float?,
    trickplay: TrickplayInfo?,
    loadThumbnail: suspend (Int) -> ImageBitmap?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val name = chapter.name?.takeUnless(Chapters::isGeneric) ?: stringResource(R.string.player_chapter_number, number)
    val spoken = spokenList(name, spokenTime(chapter.startMillis))
    Column(modifier = Modifier.width(ThumbWidth), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Card(
            onClick = onClick,
            modifier = modifier.size(ThumbWidth, ThumbHeight).spokenAs(spoken),
            shape = CardDefaults.shape(CardShape),
            colors = CardDefaults.colors(containerColor = KoiTheme.colors.videoBackground),
            scale = CardDefaults.scale(focusedScale = 1.05f),
            border = CardDefaults.border(focusedBorder = cardFocusBorder(CardRadius)),
        ) {
            Box(modifier = Modifier.fillMaxSize().notSpoken(), contentAlignment = Alignment.Center) {
                ChapterImage(chapter, number, trickplay, loadThumbnail)
                progress?.let { WatchProgressBar(it, Modifier.align(Alignment.BottomCenter)) }
            }
        }
        Text(
            text = name,
            modifier = Modifier.belowCardBorder().notSpoken(),
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = positionText(chapter.startMillis),
            modifier = Modifier.notSpoken(),
            style = MaterialTheme.typography.bodySmall,
            color = KoiTheme.colors.playerTextSecondary,
            maxLines = 1,
        )
    }
}

/** 章节图片；服务器没截时用这一章开头的拖动缩略图，都没有就显示序号。 */
@Composable
private fun ChapterImage(
    chapter: Chapter,
    number: Int,
    trickplay: TrickplayInfo?,
    loadThumbnail: suspend (Int) -> ImageBitmap?,
) {
    val image = chapter.image
    when {
        image != null -> NetworkImage(image, Modifier.fillMaxSize())
        trickplay != null -> {
            var thumbnail by remember(trickplay, chapter.startMillis) { mutableStateOf<ImageBitmap?>(null) }
            LaunchedEffect(trickplay, chapter.startMillis) {
                thumbnail = loadThumbnail(TrickplayGrid.thumbnailIndex(trickplay, chapter.startMillis))
            }
            thumbnail?.let {
                Image(
                    bitmap = it,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        else -> Text(
            text = number.toString(),
            style = MaterialTheme.typography.headlineMedium,
            color = KoiTheme.colors.playerTextSecondary,
        )
    }
}
