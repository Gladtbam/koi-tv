package io.github.gladtbam.koi.feature.library

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.gladtbam.koi.core.model.PosterSize

/** 网格卡片的最小宽度：1080p 电视上（约 960dp 宽）海报一行 8、6、5 张，横版一行 5、4、3 张。 */
internal fun PosterSize.gridCellMinWidth(landscape: Boolean): Dp = when (this) {
    PosterSize.SMALL -> if (landscape) 140.dp else 84.dp
    PosterSize.MEDIUM -> if (landscape) 180.dp else 112.dp
    PosterSize.LARGE -> if (landscape) 230.dp else 140.dp
}
