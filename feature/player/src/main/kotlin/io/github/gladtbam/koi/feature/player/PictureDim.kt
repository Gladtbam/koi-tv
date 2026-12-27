package io.github.gladtbam.koi.feature.player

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
    if (percent >= PictureBrightness.DEFAULT_PERCENT) return
    val black = KoiTheme.colors.videoBackground.copy(alpha = 1 - percent / 100f)
    Spacer(modifier = Modifier.fillMaxSize().drawBehind { drawRect(black) })
}
