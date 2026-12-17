package io.github.gladtbam.koi.feature.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import io.github.gladtbam.koi.core.designsystem.image.rememberBlurHashPainter
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.model.ItemImage
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibrary
import io.github.gladtbam.koi.core.model.MediaType

/*
 * 卡片尺寸按 1080p 电视（约 960dp 宽）设计：一行大约露出 6 张海报或 4 张横版卡片。
 */
internal val PosterWidth = 128.dp
internal val PosterHeight = 192.dp
internal val ThumbWidth = 224.dp
internal val ThumbHeight = 126.dp

private val CardShape = RoundedCornerShape(8.dp)

@Composable
internal fun PosterCard(item: MediaItem, onClick: () -> Unit, modifier: Modifier = Modifier) {
    CardWithCaption(
        width = PosterWidth,
        height = PosterHeight,
        title = item.cardTitle(),
        subtitle = item.cardSubtitle(includeEpisodeName = false),
        onClick = onClick,
        modifier = modifier,
    ) {
        MediaImage(image = item.poster, fallbackText = item.cardTitle())
        item.unplayedCount?.takeIf { it > 0 }?.let { count ->
            CountBadge(count = count, modifier = Modifier.align(Alignment.TopEnd).padding(6.dp))
        }
        item.progress?.let { ProgressBar(progress = it, modifier = Modifier.align(Alignment.BottomCenter)) }
    }
}

@Composable
internal fun ThumbCard(item: MediaItem, onClick: () -> Unit, modifier: Modifier = Modifier) {
    CardWithCaption(
        width = ThumbWidth,
        height = ThumbHeight,
        title = item.cardTitle(),
        subtitle = item.cardSubtitle(includeEpisodeName = true),
        onClick = onClick,
        modifier = modifier,
    ) {
        MediaImage(image = item.thumb, fallbackText = item.cardTitle())
        item.progress?.let { ProgressBar(progress = it, modifier = Modifier.align(Alignment.BottomCenter)) }
    }
}

@Composable
internal fun LibraryCard(library: MediaLibrary, onClick: () -> Unit, modifier: Modifier = Modifier) {
    CardWithCaption(
        width = ThumbWidth,
        height = ThumbHeight,
        title = library.name,
        subtitle = null,
        onClick = onClick,
        modifier = modifier,
    ) {
        MediaImage(image = library.image, fallbackText = library.name)
    }
}

/** 图片卡片加下方的标题。只有图片部分可以获得焦点，获得焦点时放大并加描边。 */
@Composable
private fun CardWithCaption(
    width: Dp,
    height: Dp,
    title: String,
    subtitle: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    image: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit,
) {
    Column(modifier = Modifier.width(width), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Card(
            onClick = onClick,
            modifier = modifier.size(width, height),
            shape = CardDefaults.shape(CardShape),
            colors = CardDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            scale = CardDefaults.scale(focusedScale = 1.05f),
            border = CardDefaults.border(
                focusedBorder = Border(BorderStroke(3.dp, MaterialTheme.colorScheme.onSurface), shape = CardShape),
            ),
        ) {
            Box(modifier = Modifier.fillMaxSize(), content = image)
        }
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (subtitle != null) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 服务器图片；加载出来之前显示模糊预览，没有图片时显示标题文字。 */
@Composable
private fun MediaImage(image: ItemImage?, fallbackText: String, modifier: Modifier = Modifier) {
    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (image == null) {
            Text(
                text = fallbackText,
                modifier = Modifier.padding(8.dp),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        } else {
            val placeholder = rememberBlurHashPainter(image.blurHash)
            AsyncImage(
                model = image,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                placeholder = placeholder,
                error = placeholder,
                contentScale = ContentScale.Crop,
            )
        }
    }
}

@Composable
private fun ProgressBar(progress: Float, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(4.dp)
            .background(KoiTheme.colors.progressTrack),
    ) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .fillMaxWidth(progress)
                .background(KoiTheme.colors.progressPlayed),
        )
    }
}

@Composable
private fun CountBadge(count: Int, modifier: Modifier = Modifier) {
    Text(
        text = count.toString(),
        modifier = modifier
            .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(50))
            .padding(horizontal = 8.dp, vertical = 2.dp),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onPrimary,
    )
}

/** 卡片标题：单集显示剧名，其他显示自己的名字。 */
@Composable
private fun MediaItem.cardTitle(): String =
    if (type == MediaType.EPISODE) seriesName ?: name else name

/** 卡片副标题：单集显示季和集（横版卡片再加集名），其他显示年份。 */
@Composable
private fun MediaItem.cardSubtitle(includeEpisodeName: Boolean): String? {
    if (type != MediaType.EPISODE) return productionYear?.toString()
    val season = seasonNumber
    val episode = episodeNumber
    val code = when {
        season != null && episode != null -> stringResource(R.string.home_episode_code, season, episode)
        episode != null -> stringResource(R.string.home_episode_number, episode)
        else -> null
    }
    return when {
        !includeEpisodeName -> code
        code == null -> name
        else -> stringResource(R.string.home_episode_with_name, code, name)
    }
}
