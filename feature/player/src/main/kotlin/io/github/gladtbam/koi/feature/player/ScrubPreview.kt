package io.github.gladtbam.koi.feature.player

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.model.Chapter
import io.github.gladtbam.koi.core.model.TrickplayInfo
import io.github.gladtbam.koi.core.ui.NetworkImage
import io.github.gladtbam.koi.core.ui.positionText
import kotlin.math.roundToInt

private val PREVIEW_WIDTH = 240.dp
private val PREVIEW_GAP = 12.dp

/** 把 [content] 放在下一个兄弟控件的正上方、水平方向对着 [fraction] 处，不越出左右两边。自己不占高度。 */
@Composable
internal fun AboveAnchor(fraction: Float, content: @Composable () -> Unit) {
    val gap = with(LocalDensity.current) { PREVIEW_GAP.roundToPx() }
    Layout(content = content, modifier = Modifier.fillMaxWidth()) { measurables, constraints ->
        val placeable = measurables.firstOrNull()?.measure(Constraints(maxWidth = constraints.maxWidth))
        layout(constraints.maxWidth, 0) {
            placeable ?: return@layout
            val x = (fraction * constraints.maxWidth - placeable.width / 2f).roundToInt()
                .coerceIn(0, (constraints.maxWidth - placeable.width).coerceAtLeast(0))
            placeable.place(x, -placeable.height - gap)
        }
    }
}

/**
 * 拖动预览：有缩略图时显示缩略图；没有时退而显示所在章节的图片（只是章节开头的画面），
 * 都没有就只有时间和章节名。
 */
@Composable
internal fun ScrubPreview(
    positionMillis: Long,
    chapters: List<Chapter>,
    trickplay: TrickplayInfo?,
    loadThumbnail: suspend (Int) -> ImageBitmap?,
) {
    val chapter = Chapters.at(chapters, positionMillis)
    val chapterName = chapter?.name?.takeUnless(Chapters::isGeneric)
    val chapterImage = chapter?.image?.takeIf { trickplay == null }
    Column(
        modifier = Modifier
            .then(
                if (trickplay != null || chapterImage != null) {
                    Modifier.width(PREVIEW_WIDTH)
                } else {
                    Modifier.widthIn(max = PREVIEW_WIDTH)
                },
            )
            .background(KoiTheme.colors.playerPanel, MaterialTheme.shapes.small)
            .padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (trickplay != null) {
            val index = TrickplayGrid.thumbnailIndex(trickplay, positionMillis)
            var thumbnail by remember(trickplay) { mutableStateOf<ImageBitmap?>(null) }
            // 换到别的缩略图时取消还没取完的那张；新的取到之前先显示旧的
            LaunchedEffect(index) { loadThumbnail(index)?.let { thumbnail = it } }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(trickplay.width.toFloat() / trickplay.height)
                    .background(KoiTheme.colors.videoBackground),
            ) {
                thumbnail?.let {
                    Image(
                        bitmap = it,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        } else if (chapterImage != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .background(KoiTheme.colors.videoBackground),
            ) {
                NetworkImage(chapterImage, Modifier.fillMaxSize())
            }
        }
        Text(text = positionText(positionMillis), style = MaterialTheme.typography.titleSmall)
        chapterName?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
