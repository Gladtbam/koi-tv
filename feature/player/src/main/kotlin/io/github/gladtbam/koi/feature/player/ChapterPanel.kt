package io.github.gladtbam.koi.feature.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ListItem
import androidx.tv.material3.LocalTextStyle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.designsystem.theme.withoutShadowOnDarkContent
import io.github.gladtbam.koi.core.model.Chapter
import io.github.gladtbam.koi.core.ui.NetworkImage
import io.github.gladtbam.koi.core.ui.positionText
import io.github.gladtbam.koi.core.ui.tryRequestFocus

private val PanelWidth = 480.dp
private val ImageWidth = 144.dp

/**
 * 右侧的章节列表：章节图片、名字和开始时间。选一章跳到它的开头，面板随即收起；返回键收起。
 * 服务器没截章节图片时只有名字和时间。
 */
@Composable
internal fun ChapterPanel(
    chapters: List<Chapter>,
    positionMillis: Long,
    onSelect: (Chapter) -> Unit,
    modifier: Modifier = Modifier,
) {
    val current = remember(chapters, positionMillis) {
        chapters.indexOfLast { it.startMillis <= positionMillis }.coerceAtLeast(0)
    }
    // 第 0 项是标题，当前章节是第 current + 1 项；让它的上一章在最上面，打开时它一定已经排好，能拿到焦点
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = current)
    val currentFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        currentFocus.tryRequestFocus()
    }
    // 有一章有图，就给每一章都留出图的位置，免得文字参差不齐
    val withImages = chapters.any { it.image != null }

    LazyColumn(
        state = listState,
        modifier = modifier
            .fillMaxHeight()
            .width(PanelWidth)
            .background(KoiTheme.colors.playerSidePanel),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = KoiDimens.SafeAreaVertical),
    ) {
        item(key = "title") {
            Text(
                text = stringResource(R.string.player_chapters),
                style = MaterialTheme.typography.titleMedium,
                color = KoiTheme.colors.playerTextSecondary,
                modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 8.dp),
            )
        }
        itemsIndexed(chapters, key = { _, chapter -> chapter.startMillis }) { index, chapter ->
            val title = chapter.name?.takeUnless(Chapters::isGeneric)
                ?: stringResource(R.string.player_chapter_number, index + 1)
            ListItem(
                selected = index == current,
                onClick = { onSelect(chapter) },
                headlineContent = {
                    Text(
                        title,
                        style = LocalTextStyle.current.withoutShadowOnDarkContent(),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                supportingContent = {
                    Text(positionText(chapter.startMillis), style = LocalTextStyle.current.withoutShadowOnDarkContent())
                },
                leadingContent = if (withImages) {
                    { ChapterImage(chapter) }
                } else {
                    null
                },
                modifier = if (index == current) Modifier.focusRequester(currentFocus) else Modifier,
            )
        }
    }
}

@Composable
private fun ChapterImage(chapter: Chapter) {
    Box(
        modifier = Modifier
            .width(ImageWidth)
            .aspectRatio(16f / 9f)
            .clip(MaterialTheme.shapes.extraSmall)
            .background(KoiTheme.colors.videoBackground),
    ) {
        chapter.image?.let { NetworkImage(it, Modifier.fillMaxSize()) }
    }
}
