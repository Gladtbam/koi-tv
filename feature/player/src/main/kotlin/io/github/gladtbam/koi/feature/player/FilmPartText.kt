package io.github.gladtbam.koi.feature.player

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType

/** 分段影片放到了第几段，比如“第 2 段，共 3 段”；不是分段影片时为 null。 */
@Composable
internal fun filmPartText(item: MediaItem): String? =
    item.part?.let { stringResource(R.string.player_film_part, it.number, it.count) }

private val MediaItem.inSeries: Boolean get() = type == MediaType.EPISODE && seriesId != null

/** 有没有上一段；剧集总是当作有上一集，到头时再提示。 */
internal val MediaItem.canGoPrevious: Boolean get() = inSeries || (part?.number ?: 1) > 1

/** 有没有下一段；剧集总是当作有下一集，到头时再提示。 */
internal val MediaItem.canGoNext: Boolean get() = inSeries || part?.let { it.number < it.count } == true
