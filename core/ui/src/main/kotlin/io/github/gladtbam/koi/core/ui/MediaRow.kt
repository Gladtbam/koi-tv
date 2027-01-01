package io.github.gladtbam.koi.core.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType

/**
 * 媒体库列表视图里的一行：左边是海报（[landscape] 时是横版图片），右边是片名，年份、是不是连载中、评分、集数或片长、看了多少，
 * 和两行简介。
 * [onLongClick] 在按住确认键时调用，用来打开卡片菜单。
 */
@Composable
fun MediaRow(
    item: MediaItem,
    landscape: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
) {
    val facts = joinWithDot(
        listOfNotNull(
            item.cardSubtitle(includeEpisodeName = true),
            if (item.continuing) stringResource(R.string.ui_series_continuing) else null,
            item.communityRating?.let { stringResource(R.string.ui_rating, it) },
            item.episodeCount?.let { pluralStringResource(R.plurals.ui_episode_count, it, it) },
            // 剧集的片长是一集的，和集数放在一起容易误会
            item.runTimeMillis?.takeIf { item.type != MediaType.SERIES }?.let { durationText(it) },
            watchedText(item),
        ),
    )
    // 简介里可能分段，两行里不留空行
    val overview = remember(item.overview) { item.overview?.replace(BLANKS, " ")?.trim().orEmpty() }
    ActionListItem(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier.playsOnPlayKey(item),
        headlineContent = { Text(workTitle(item), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Column {
                if (facts.isNotEmpty()) Text(facts, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (overview.isNotEmpty()) Text(overview, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        },
        leadingContent = {
            Box(
                modifier = Modifier
                    .size(
                        if (landscape) RowThumbWidth else RowPosterWidth,
                        if (landscape) RowThumbHeight else RowPosterHeight,
                    )
                    .clip(MaterialTheme.shapes.extraSmall)
                    .notSpoken(),
            ) {
                MediaImage(image = if (landscape) item.thumb else item.poster, fallbackText = "")
                item.progress?.let {
                    WatchProgressBar(progress = it, modifier = Modifier.align(Alignment.BottomCenter))
                }
            }
        },
    )
}

/** 看完了、还剩几集没看或者看到哪儿；一点没看时不写。 */
@Composable
private fun watchedText(item: MediaItem): String? {
    val left = item.unplayedCount?.takeIf { it > 0 }
    return when {
        item.played -> stringResource(R.string.ui_played)
        left != null -> if (left == item.episodeCount) {
            null
        } else {
            pluralStringResource(
                R.plurals.ui_spoken_unplayed,
                left,
                left,
            )
        }
        else -> progressText(item)
    }
}

private val RowPosterWidth = 56.dp
private val RowPosterHeight = 84.dp
private val RowThumbWidth = 128.dp
private val RowThumbHeight = 72.dp

private val BLANKS = Regex("\\s+")
