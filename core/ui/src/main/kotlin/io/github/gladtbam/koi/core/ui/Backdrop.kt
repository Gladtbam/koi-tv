package io.github.gladtbam.koi.core.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.tv.material3.MaterialTheme
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import io.github.gladtbam.koi.core.designsystem.image.rememberBlurHashPainter
import io.github.gladtbam.koi.core.model.ItemImage

/*
 * 背景图压在渐隐层下面，细节看不清，不用原图分辨率：
 * 1280 宽在 1080p 电视上略有放大，但解码后的内存只有原图的一半左右。
 */
private const val BACKDROP_WIDTH_PX = 1280
private const val BACKDROP_HEIGHT_PX = 720

/** 详情页的大幅背景图：放在右上角，左边和下边渐隐到背景色，压在上面的文字也看得清。 */
@Composable
fun Backdrop(image: ItemImage?, modifier: Modifier = Modifier) {
    if (image == null) return
    val context = LocalPlatformContext.current
    val request = remember(image, context) {
        ImageRequest.Builder(context).data(image).size(BACKDROP_WIDTH_PX, BACKDROP_HEIGHT_PX).build()
    }
    val background = MaterialTheme.colorScheme.background
    Box(modifier = modifier.fillMaxSize()) {
        AsyncImage(
            model = request,
            contentDescription = null,
            placeholder = rememberBlurHashPainter(image.blurHash),
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .fillMaxWidth(0.75f)
                .aspectRatio(16f / 9f)
                .drawWithCache {
                    // 渐变到同一种颜色的透明版本，中间不会出现发灰的过渡带
                    val clear = background.copy(alpha = 0f)
                    val left = Brush.horizontalGradient(
                        0f to background,
                        0.25f to background.copy(alpha = 0.8f),
                        0.65f to clear,
                    )
                    val bottom = Brush.verticalGradient(0.5f to clear, 1f to background)
                    onDrawWithContent {
                        drawContent()
                        drawRect(left)
                        drawRect(bottom)
                    }
                },
        )
    }
}
