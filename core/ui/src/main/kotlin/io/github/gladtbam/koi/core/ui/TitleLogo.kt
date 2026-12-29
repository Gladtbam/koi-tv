package io.github.gladtbam.koi.core.ui

import androidx.annotation.ColorInt
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.model.ItemImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 代替片名的标志图，见 [rememberTitleLogo]。[image] 在加载完之前为 null。 */
@Stable
class TitleLogo internal constructor(internal val image: ImageBitmap?)

/**
 * 加载作品的标志图（[io.github.gladtbam.koi.core.model.MediaItem.logo]）。返回 null 时用文字显示片名：
 * 没有标志图、加载失败，或者在页面的底色上看不清：深色主题里全黑的看不清（服务器上大约每十几张有一张），
 * 浅色主题里全白的看不清。
 *
 * 标志图上的字常常是原文或英文，用了标志图时，片名也要用小字写在旁边。
 */
@Composable
fun rememberTitleLogo(image: ItemImage?): TitleLogo? {
    val context = LocalPlatformContext.current
    val density = LocalDensity.current
    val onLight = KoiTheme.style.isLight
    var logo by remember(image) { mutableStateOf(image?.let { TitleLogo(null) }) }
    LaunchedEffect(image, onLight) {
        if (image == null) return@LaunchedEffect
        val (width, height) = with(density) { MaxWidth.roundToPx() to Height.roundToPx() }
        logo = loadLogo(context, image, width, height, onLight)?.let(::TitleLogo)
    }
    return logo
}

/** 标志图，高度固定，加载完时下面的内容不会跳动；图比这个位置小时按 [alignment] 靠边。 */
@Composable
fun TitleLogoImage(logo: TitleLogo, alignment: Alignment, modifier: Modifier = Modifier) {
    Box(modifier = modifier.height(Height).widthIn(max = MaxWidth)) {
        logo.image?.let {
            Image(
                bitmap = it,
                // 片名在旁边有文字
                contentDescription = null,
                modifier = Modifier.height(Height).widthIn(max = MaxWidth),
                alignment = alignment,
                contentScale = ContentScale.Fit,
            )
        }
    }
}

private suspend fun loadLogo(
    context: PlatformContext,
    image: ItemImage,
    width: Int,
    height: Int,
    onLight: Boolean,
): ImageBitmap? {
    val request = ImageRequest.Builder(context)
        .data(image)
        .size(width, height)
        // 要读像素，不能放在显存里
        .allowHardware(false)
        .build()
    val result = SingletonImageLoader.get(context).execute(request) as? SuccessResult ?: return null
    return withContext(Dispatchers.Default) {
        val bitmap = result.image.toBitmap()
        bitmap.takeIf { isLogoReadable(it.width, it.height, onLight, it::getPixel) }?.asImageBitmap()
    }
}

/**
 * 标志图放在页面的底色上看得清：不透明的部分里，深色背景上有足够多亮的像素，浅色背景（[onLight]）上有足够多暗的。
 * 又窄又高的缩小后认不出字，整块不透明的不是标志而是带底色的图片，也都不用。
 */
internal fun isLogoReadable(width: Int, height: Int, onLight: Boolean, pixel: (x: Int, y: Int) -> Int): Boolean {
    if (width < height * MIN_ASPECT) return false
    // 隔几个取一个，大约看两千个像素
    val step = (width / SAMPLES_PER_ROW).coerceAtLeast(1)
    var total = 0
    var opaque = 0
    var distinct = 0
    for (y in 0 until height step step) {
        for (x in 0 until width step step) {
            val color = pixel(x, y)
            total++
            if (color ushr 24 < 128) continue
            opaque++
            if (if (onLight) brightness(color) < DARK else brightness(color) > BRIGHT) distinct++
        }
    }
    return opaque > 0 && opaque < total * MAX_OPAQUE_SHARE && distinct >= opaque * MIN_DISTINCT_SHARE
}

/** 0 到 1，按人眼对三种颜色的敏感程度加权。 */
private fun brightness(@ColorInt color: Int): Float {
    val red = color shr 16 and 0xFF
    val green = color shr 8 and 0xFF
    val blue = color and 0xFF
    return (0.2126f * red + 0.7152f * green + 0.0722f * blue) / 255f
}

private val Height = 80.dp
private val MaxWidth = 360.dp

private const val SAMPLES_PER_ROW = 80
private const val MIN_ASPECT = 0.8f
private const val BRIGHT = 0.35f

/** 浅色背景的亮度有九成多，暗到这个程度才分得开。 */
private const val DARK = 0.55f
private const val MIN_DISTINCT_SHARE = 0.15f
private const val MAX_OPAQUE_SHARE = 0.97f
