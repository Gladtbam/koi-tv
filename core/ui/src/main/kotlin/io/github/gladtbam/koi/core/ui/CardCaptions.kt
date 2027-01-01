package io.github.gladtbam.koi.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import kotlin.math.roundToInt

/** 看了一部分时念看到了哪里。 */
@Composable
internal fun progressText(item: MediaItem): String? =
    item.progress?.let { stringResource(R.string.ui_spoken_progress, (it * 100).roundToInt()) }

/** 卡片副标题：单集显示季和集（横版卡片再加集名），季显示第几季，其他显示年份，设置里选了时再加评分（[rating]）和原名。 */
@Composable
internal fun MediaItem.cardSubtitle(
    includeEpisodeName: Boolean,
    episodesSoFar: Boolean = false,
    rating: Boolean = false,
): String? {
    // 最近添加里，一季一次加了几集时列的是这一季。标题写剧名，见 [workTitle]
    if (type == MediaType.SEASON && seriesName != null) return name
    if (type != MediaType.EPISODE) {
        val soFar = episodeCount?.takeIf { episodesSoFar && continuing }
            ?.let { pluralStringResource(R.plurals.ui_episodes_so_far, it, it) }
        val score = communityRating?.takeIf { rating }?.let { stringResource(R.string.ui_rating, it) }
        return joinWithDot(
            listOfNotNull(
                // 一行放不下两样。连载中的剧更想知道出到第几集了；这一段长，评分写在它前面才看得到
                score.takeIf { soFar != null },
                soFar ?: productionYear?.toString(),
                score.takeIf { soFar == null },
                addedOriginalTitle(this),
            ),
        ).ifEmpty { null }
    }
    val code = episodeCode(this)
    return when {
        !includeEpisodeName -> code
        code == null -> name
        else -> stringResource(R.string.ui_joined_with_dot, code, name)
    }
}
