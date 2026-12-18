package io.github.gladtbam.koi.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import io.github.gladtbam.koi.core.designsystem.image.rememberBlurHashPainter
import io.github.gladtbam.koi.core.model.ItemImage

/** 服务器上的图片。加载出来之前、加载失败时都显示模糊预览；按显示尺寸向服务器要图。 */
@Composable
fun NetworkImage(image: ItemImage, modifier: Modifier = Modifier, contentScale: ContentScale = ContentScale.Crop) {
    val placeholder = rememberBlurHashPainter(image.blurHash)
    AsyncImage(
        model = image,
        contentDescription = null,
        modifier = modifier,
        placeholder = placeholder,
        error = placeholder,
        contentScale = contentScale,
    )
}
