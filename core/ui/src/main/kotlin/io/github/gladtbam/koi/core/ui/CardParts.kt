package io.github.gladtbam.koi.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.model.ItemImage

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

/** 左上角的“新”：上次打开 Koi 之后才入库的。 */
@Composable
internal fun BoxScope.NewBadge() {
    Badge(text = stringResource(R.string.ui_new), modifier = Modifier.align(Alignment.TopStart).padding(6.dp))
}

/** 右上角的“已看”。 */
@Composable
internal fun BoxScope.PlayedBadge() {
    Badge(text = stringResource(R.string.ui_played), modifier = Modifier.align(Alignment.TopEnd).padding(6.dp))
}

@Composable
internal fun Badge(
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
