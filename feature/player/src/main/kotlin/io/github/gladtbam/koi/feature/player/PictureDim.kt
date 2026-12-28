package io.github.gladtbam.koi.feature.player

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.model.PictureBrightness

/**
 * 把整个播放页压暗到 [percent]，连同字幕和控制栏。视频在界面后面的 Surface 上，盖一层半透明的黑色最省事，
 * 也不用管它是硬件还是软件解码、是不是 HDR。放在播放页的最上面。
 */
@Composable
internal fun PictureDim(percent: Int) {
    // 慢一点变：到了夜里那段时间自己调暗时，突然暗一大截会以为出了问题
    val alpha = animateFloatAsState(1 - percent / 100f, tween(DIM_MILLIS))
    if (percent >= PictureBrightness.DEFAULT_PERCENT && alpha.value == 0f) return
    val black = KoiTheme.colors.videoBackground
    Spacer(modifier = Modifier.fillMaxSize().drawBehind { drawRect(black, alpha = alpha.value) })
}

private const val DIM_MILLIS = 400
