package io.github.gladtbam.koi.core.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.tv.material3.MaterialTheme
import coil3.compose.AsyncImage
import io.github.gladtbam.koi.core.designsystem.image.rememberBlurHashPainter
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.model.ItemImage
import kotlinx.coroutines.delay

/*
 * 背景图压在渐隐层下面，细节看不清，不用原图分辨率：
 * 1280 宽在 1080p 电视上略有放大，但解码后的内存只有原图的一半左右。
 */
private const val BACKDROP_WIDTH_PX = 1280
private const val BACKDROP_HEIGHT_PX = 720
private const val CROSSFADE_MILLIS = 400
private const val LIGHT_EXTRA_DIM = 0.5f

/**
 * 铺满整个屏幕的大幅背景图，左边和下边渐隐到页面的底色（[MaterialTheme] 的 surface，和页面的 Surface 一致，
 * 不然渐隐的尽头和页面颜色对不上，会看到一条直边），压在上面的文字也看得清。换图时淡入淡出。
 *
 * [dim] 是整张图再压暗的程度：首页和媒体库的背景图后面还有一排排卡片和标题，要压暗一些。
 * 浅色主题里是变淡，而且都要再淡一些：深色的字压在图上比浅色的字更容易看不清。
 */
@Composable
fun Backdrop(image: ItemImage?, modifier: Modifier = Modifier, dim: Float = 0f) {
    val fade = MaterialTheme.colorScheme.surface
    val cover = if (KoiTheme.style.isLight) 1f - (1f - dim) * (1f - LIGHT_EXTRA_DIM) else dim
    Box(
        modifier = modifier
            .fillMaxSize()
            .drawWithCache {
                // 渐变到同一种颜色的透明版本，中间不会出现发灰的过渡带
                val clear = fade.copy(alpha = 0f)
                val left = Brush.horizontalGradient(
                    0f to fade,
                    0.35f to fade.copy(alpha = 0.9f),
                    0.55f to fade.copy(alpha = 0.6f),
                    0.8f to clear,
                )
                val bottom = Brush.verticalGradient(0.45f to clear, 1f to fade)
                onDrawWithContent {
                    drawContent()
                    if (cover > 0f) drawRect(fade.copy(alpha = cover))
                    drawRect(left)
                    drawRect(bottom)
                }
            },
    ) {
        Crossfade(
            targetState = image,
            animationSpec = tween<Float>(CROSSFADE_MILLIS).unlessDisabled(),
            label = "backdrop",
        ) { shown ->
            if (shown != null) BackdropImage(shown)
        }
    }
}

/**
 * 跟着焦点换的背景图：[image] 是焦点所在那一项的。设置里关掉以后不显示，也就不下载。
 * 换得很快时等停下来再换，见 [rememberSettled]。
 */
@Composable
fun FollowingBackdrop(image: ItemImage?, dim: Float) {
    if (LocalInterfaceEffects.current.backdropFollowsFocus) Backdrop(rememberSettled(image), dim = dim)
}

@Composable
private fun BackdropImage(image: ItemImage) {
    AsyncImage(
        model = rememberImageRequest(image) { size(BACKDROP_WIDTH_PX, BACKDROP_HEIGHT_PX) },
        contentDescription = null,
        placeholder = rememberBlurHashPainter(image.blurHash),
        contentScale = ContentScale.Crop,
        modifier = Modifier.fillMaxSize(),
    )
}

/**
 * [value] 停住 [delayMillis] 毫秒不变以后才返回它。按住方向键快速划过一排卡片时，
 * 中间经过的那些不去加载背景图，弱设备上不会因为解码一张张大图而卡顿。
 */
@Composable
fun <T> rememberSettled(value: T, delayMillis: Long = 350): T {
    var settled by remember { mutableStateOf(value) }
    LaunchedEffect(value) {
        delay(delayMillis)
        settled = value
    }
    return settled
}
