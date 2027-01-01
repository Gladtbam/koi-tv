package io.github.gladtbam.koi.feature.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.ui.CardRow
import io.github.gladtbam.koi.core.ui.PosterHeight
import io.github.gladtbam.koi.core.ui.PosterWidth
import io.github.gladtbam.koi.core.ui.ThumbHeight
import io.github.gladtbam.koi.core.ui.ThumbWidth
import io.github.gladtbam.koi.core.ui.notSpoken

private const val SKELETON_CARDS = 8
private val SkeletonTitleWidth = 120.dp
private val SkeletonTitleHeight = 18.dp

/** 首页还在读取时的占位：和读完以后一样的排版，卡片的位置先放灰色块，换成真内容时页面不跳。 */
@Composable
internal fun HomeSkeleton(accountName: String, serverName: String) {
    Column(
        // 读屏念 LoadingFocus 上的
        modifier = Modifier.fillMaxSize().notSpoken(),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        HomeHeader(accountName = accountName, serverName = serverName)
        SkeletonRow(width = ThumbWidth, height = ThumbHeight)
        SkeletonRow(width = PosterWidth, height = PosterHeight)
        SkeletonRow(width = PosterWidth, height = PosterHeight)
    }
}

@Composable
private fun SkeletonRow(width: Dp, height: Dp) {
    val color = MaterialTheme.colorScheme.surfaceVariant
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(
            modifier = Modifier
                .padding(horizontal = KoiDimens.SafeAreaHorizontal)
                .size(SkeletonTitleWidth, SkeletonTitleHeight)
                .background(color, RoundedCornerShape(4.dp)),
        )
        // 和 CardRow 一样的边距和间隔。这一排按实际宽度排开（比屏幕宽），超出屏幕的部分裁掉
        Box(modifier = Modifier.fillMaxWidth().clipToBounds()) {
            Row(
                modifier = Modifier
                    .wrapContentWidth(Alignment.Start, unbounded = true)
                    .padding(horizontal = KoiDimens.SafeAreaHorizontal, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                repeat(SKELETON_CARDS) {
                    Box(modifier = Modifier.size(width, height).background(color, RoundedCornerShape(8.dp)))
                }
            }
        }
    }
}
