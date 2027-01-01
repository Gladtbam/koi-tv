package io.github.gladtbam.koi.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.model.ItemImage
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import kotlin.math.roundToInt

/*
 * 卡片尺寸按 1080p 电视（约 960dp 宽）设计：一行大约露出 6 张海报或 4 张横版卡片。
 */
val PosterWidth = 128.dp
val PosterHeight = 192.dp
val ThumbWidth = 224.dp
val ThumbHeight = 126.dp

/** 演职人员的头像比海报小一号，一行多露出几个人。 */
val PersonWidth = 104.dp
val PersonHeight = 156.dp

private val CardRadius = 8.dp
private val CardShape = RoundedCornerShape(CardRadius)

/** 没有文件的单集，图片变暗到这么多。 */
private const val MISSING_IMAGE_ALPHA = 0.35f

/**
 * 竖版海报卡片：电影、剧集。
 *
 * [fillWidth] 为 true 时宽度占满所在的格子、高度按比例算，媒体库网格按屏宽排列时用；否则是固定的 [PosterWidth]。
 * [isNew] 为 true 时在左上角标“新”。[onLongClick] 在按住确认键时调用，用来打开卡片菜单。
 */
@Composable
fun PosterCard(
    item: MediaItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    fillWidth: Boolean = false,
    isNew: Boolean = false,
    /** 片名下面写片长，不写年份。 */
    showRuntime: Boolean = false,
    /** 连载中的剧写出到第几集了，不写年份。 */
    episodesSoFar: Boolean = true,
    onLongClick: (() -> Unit)? = null,
) {
    CardWithCaption(
        width = PosterWidth,
        height = PosterHeight,
        fillWidth = fillWidth,
        title = workTitle(item),
        subtitle = item.runTimeMillis?.takeIf { showRuntime }?.let { durationText(it) }
            ?: item.cardSubtitle(includeEpisodeName = false, episodesSoFar = episodesSoFar),
        state = spokenList(
            if (isNew) stringResource(R.string.ui_spoken_new) else null,
            item.unplayedCount?.takeIf {
                it > 0
            }?.let { pluralStringResource(R.plurals.ui_spoken_unplayed, it, it) } ?: progressText(item),
        ),
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier.playsOnPlayKey(item),
    ) {
        MediaImage(image = item.poster, fallbackText = workTitle(item))
        if (isNew) NewBadge()
        item.unplayedCount?.takeIf { it > 0 }?.let { count ->
            Badge(text = count.toString(), modifier = Modifier.align(Alignment.TopEnd).padding(6.dp))
        }
        item.progress?.let { WatchProgressBar(progress = it, modifier = Modifier.align(Alignment.BottomCenter)) }
    }
}

/**
 * 横版卡片：继续观看、接下来、家庭视频。[fillWidth]、[isNew]、[onLongClick] 同 [PosterCard]。
 * [showTimeLeft] 为 true 时，看了一部分的在右下角写还剩多久；服务器不知道片长时不写。
 */
@Composable
fun ThumbCard(
    item: MediaItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    fillWidth: Boolean = false,
    isNew: Boolean = false,
    showTimeLeft: Boolean = false,
    onLongClick: (() -> Unit)? = null,
) {
    val timeLeft = item.timeLeftMillis?.takeIf { showTimeLeft }
        ?.let { stringResource(R.string.ui_time_left, durationText(it)) }
    CardWithCaption(
        width = ThumbWidth,
        height = ThumbHeight,
        fillWidth = fillWidth,
        title = workTitle(item),
        subtitle = item.cardSubtitle(includeEpisodeName = true),
        state = if (isNew) stringResource(R.string.ui_spoken_new) else timeLeft ?: progressText(item),
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier.playsOnPlayKey(item),
    ) {
        MediaImage(image = item.thumb, fallbackText = workTitle(item))
        if (isNew) NewBadge()
        if (timeLeft != null) {
            Badge(
                text = timeLeft,
                modifier = Modifier.align(Alignment.BottomEnd).padding(horizontal = 6.dp, vertical = 10.dp),
                color = MaterialTheme.colorScheme.surface,
                textColor = MaterialTheme.colorScheme.onSurface,
            )
        }
        item.progress?.let { WatchProgressBar(progress = it, modifier = Modifier.align(Alignment.BottomCenter)) }
    }
}

/** 剧集页里的单集卡片：标题是集名，不重复剧名。 */
@Composable
fun EpisodeCard(
    item: MediaItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
) {
    val number = episodeNumberText(item)
    val runtime = item.runTimeMillis?.let { durationText(it) }
    CardWithCaption(
        width = ThumbWidth,
        height = ThumbHeight,
        title = item.name.ifBlank { number.orEmpty() },
        subtitle = joinWithDot(listOfNotNull(number, runtime)).ifEmpty { null },
        state = if (item.played) stringResource(R.string.ui_played) else progressText(item),
        onClick = onClick,
        modifier = modifier.playsOnPlayKey(item),
        onLongClick = onLongClick,
    ) {
        MediaImage(image = item.thumb, fallbackText = item.name)
        if (item.played) {
            Badge(text = stringResource(R.string.ui_played), modifier = Modifier.align(Alignment.TopEnd).padding(6.dp))
        }
        item.progress?.let { WatchProgressBar(progress = it, modifier = Modifier.align(Alignment.BottomCenter)) }
    }
}

/**
 * 剧集页里没有文件的单集，画面变暗。[airDate] 不为 null 时是还没播出的，写上哪天播出。
 */
@Composable
fun MissingEpisodeCard(item: MediaItem, airDate: String?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val number = episodeNumberText(item)
    val state = stringResource(if (airDate != null) R.string.ui_episode_unaired else R.string.ui_episode_missing)
    CardWithCaption(
        width = ThumbWidth,
        height = ThumbHeight,
        title = item.name.ifBlank { number.orEmpty() },
        subtitle = joinWithDot(listOfNotNull(number, airDate)).ifEmpty { null },
        state = state,
        onClick = onClick,
        modifier = modifier.onPlayKey(onClick),
        titleColor = MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        MediaImage(image = item.thumb, fallbackText = item.name, modifier = Modifier.alpha(MISSING_IMAGE_ALPHA))
        Badge(
            text = state,
            modifier = Modifier.align(Alignment.TopEnd).padding(6.dp),
            color = MaterialTheme.colorScheme.surface,
            textColor = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** 演职人员卡片：竖版头像，下面是名字和 [subtitle]（演的角色或分工）。没有头像时显示名字。 */
@Composable
fun PersonCard(name: String, subtitle: String?, image: ItemImage?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    CardWithCaption(
        width = PersonWidth,
        height = PersonHeight,
        title = name,
        subtitle = subtitle,
        onClick = onClick,
        modifier = modifier,
    ) {
        MediaImage(image = image, fallbackText = name)
    }
}

/** 一行最后打开完整列表的卡片，大小和这一行的其他卡片一样，中间写 [text]。 */
@Composable
fun MoreCard(text: String, landscape: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    CardWithCaption(
        width = if (landscape) ThumbWidth else PosterWidth,
        height = if (landscape) ThumbHeight else PosterHeight,
        title = "",
        subtitle = null,
        spoken = text,
        onClick = onClick,
        modifier = modifier,
    ) {
        Text(
            text = text,
            modifier = Modifier.align(Alignment.Center).padding(8.dp),
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * 图片卡片加下方的标题。只有图片部分可以获得焦点，获得焦点时放大并加描边；读屏念标题、副标题和 [state]
 * （图片上的角标、进度条说的事）。
 */
@Composable
private fun CardWithCaption(
    width: Dp,
    height: Dp,
    title: String,
    subtitle: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    fillWidth: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    state: String? = null,
    titleColor: Color = Color.Unspecified,
    spoken: String = spokenList(title, subtitle, state),
    image: @Composable BoxScope.() -> Unit,
) {
    val captionScroll = rememberCaptionScroll()
    Column(
        modifier = if (fillWidth) Modifier.fillMaxWidth() else Modifier.width(width),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Card(
            onClick = onClick,
            // 给了长按的操作，按久一点就不算按一下：简洁界面没有菜单，不能给
            onLongClick = onLongClick.takeUnless { LocalInterfaceEffects.current.simple },
            modifier = (
                if (fillWidth) {
                    modifier.fillMaxWidth().aspectRatio(width / height)
                } else {
                    modifier.size(
                        width,
                        height,
                    )
                }
                )
                .onFocusChanged { captionScroll.onFocus(it.isFocused) }
                .spokenAs(spoken),
            shape = CardDefaults.shape(CardShape),
            colors = CardDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            scale = CardDefaults.scale(focusedScale = 1.05f),
            border = CardDefaults.border(focusedBorder = cardFocusBorder(CardRadius)),
        ) {
            Box(modifier = Modifier.fillMaxSize().notSpoken(), content = image)
        }
        CaptionLine(
            text = title,
            scroll = captionScroll,
            style = MaterialTheme.typography.bodyMedium,
            color = titleColor,
            modifier = Modifier.belowCardBorder(),
        )
        if (subtitle != null) {
            CaptionLine(
                text = subtitle,
                scroll = captionScroll,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 服务器图片；加载出来之前显示模糊预览，没有图片时显示标题文字。 */
@Composable
internal fun MediaImage(image: ItemImage?, fallbackText: String, modifier: Modifier = Modifier) {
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
            NetworkImage(image, Modifier.fillMaxSize())
        }
    }
}

/** 看到哪儿的细进度条，贴在卡片或图片底边。不在图片上时，[track] 用 progressTrack。 */
@Composable
fun WatchProgressBar(
    progress: Float,
    modifier: Modifier = Modifier,
    track: Color = KoiTheme.colors.imageProgressTrack,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(4.dp)
            .background(track),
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
private fun BoxScope.NewBadge() {
    Badge(text = stringResource(R.string.ui_new), modifier = Modifier.align(Alignment.TopStart).padding(6.dp))
}

@Composable
private fun Badge(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    textColor: Color = MaterialTheme.colorScheme.onPrimary,
) {
    Text(
        text = text,
        modifier = modifier
            .background(color, RoundedCornerShape(50))
            .padding(horizontal = 8.dp, vertical = 2.dp),
        style = MaterialTheme.typography.labelSmall,
        color = textColor,
    )
}

/** 看了一部分时念看到了哪里。 */
@Composable
internal fun progressText(item: MediaItem): String? =
    item.progress?.let { stringResource(R.string.ui_spoken_progress, (it * 100).roundToInt()) }

/** 卡片副标题：单集显示季和集（横版卡片再加集名），季显示第几季，其他显示年份，设置里选了时再加原名。 */
@Composable
internal fun MediaItem.cardSubtitle(includeEpisodeName: Boolean, episodesSoFar: Boolean = false): String? {
    // 最近添加里，一季一次加了几集时列的是这一季。标题写剧名，见 [workTitle]
    if (type == MediaType.SEASON && seriesName != null) return name
    if (type != MediaType.EPISODE) {
        val soFar = episodeCount?.takeIf { episodesSoFar && continuing }
        return joinWithDot(
            listOfNotNull(
                // 一行放不下两样。连载中的剧更想知道出到第几集了
                soFar?.let { pluralStringResource(R.plurals.ui_episodes_so_far, it, it) } ?: productionYear?.toString(),
                addedOriginalTitle(this),
            ),
        ).ifEmpty { null }
    }
    val code = episodeCode(this)
    return when {
        !includeEpisodeName -> code
        code == null -> name
        else -> stringResource(R.string.ui_joined_with_dot, code, name)
    }
}
