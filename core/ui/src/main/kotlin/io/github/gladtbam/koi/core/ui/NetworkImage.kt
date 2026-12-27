package io.github.gladtbam.koi.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.request.crossfade
import io.github.gladtbam.koi.core.designsystem.image.rememberBlurHashPainter
import io.github.gladtbam.koi.core.model.ItemImage

/** 服务器上的图片。加载出来之前、加载失败时都显示模糊预览；按显示尺寸向服务器要图。 */
@Composable
fun NetworkImage(image: ItemImage, modifier: Modifier = Modifier, contentScale: ContentScale = ContentScale.Crop) {
    val placeholder = rememberBlurHashPainter(image.blurHash)
    AsyncImage(
        model = rememberImageRequest(image),
        contentDescription = null,
        modifier = modifier,
        placeholder = placeholder,
        error = placeholder,
        contentScale = contentScale,
    )
}

/** 关掉了动画时图片直接显示，不淡入；没关时照图片加载层的设置来。 */
@Composable
internal fun rememberImageRequest(image: ItemImage, configure: ImageRequest.Builder.() -> Unit = {}): ImageRequest {
    val context = LocalPlatformContext.current
    val animations = LocalInterfaceEffects.current.animations
    return remember(image, context, animations) {
        ImageRequest.Builder(context).data(image).apply(configure).apply { if (!animations) crossfade(false) }.build()
    }
}
