package io.github.gladtbam.koi.feature.detail

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.model.ItemDetail
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.ui.Overview
import io.github.gladtbam.koi.core.ui.OverviewPart
import io.github.gladtbam.koi.core.ui.R as UiR
import io.github.gladtbam.koi.core.ui.TitleLogoImage
import io.github.gladtbam.koi.core.ui.durationText
import io.github.gladtbam.koi.core.ui.episodeCode
import io.github.gladtbam.koi.core.ui.joinWithDot
import io.github.gladtbam.koi.core.ui.loopsAround
import io.github.gladtbam.koi.core.ui.otherTitle
import io.github.gladtbam.koi.core.ui.rememberTitleLogo
import io.github.gladtbam.koi.core.ui.screenWidth
import io.github.gladtbam.koi.core.ui.seriesTitle
import io.github.gladtbam.koi.core.ui.spokenNow
import io.github.gladtbam.koi.core.ui.workTitle
import kotlin.math.roundToInt

/** 文字占去掉边距后的七成宽，右边留给背景图。按比例算，界面调大时也不会压到背景图亮的那一侧。 */
internal const val INFO_WIDTH_FRACTION = 0.7f

/** 标题、基本信息、技术标签、简介和按钮。 */
@Composable
internal fun InfoSection(
    detail: ItemDetail,
    mediaBadges: List<String>,
    /** 从下面移上来时焦点先到这个按钮，之后回到上次停留的按钮。 */
    buttonsEntry: FocusRequester,
    modifier: Modifier = Modifier,
    /** 基本信息下面的一行：还剩多少没看，现在开始看几点结束，上次什么时候看的。 */
    progress: String? = null,
    overview: String? = detail.overview,
    /** 为 true 时简介固定占 [OVERVIEW_LINES] 行，换成别的简介时下面的内容不会跳动。 */
    reserveOverviewLines: Boolean = false,
    /** 按下简介后看到的完整内容。 */
    overviewParts: List<OverviewPart> = listOfNotNull(detail.overview?.let { OverviewPart(null, it) }),
    /** 简介能获得焦点时用，见 [Overview]。 */
    overviewModifier: Modifier = Modifier,
    /** 收藏或标记看过没存上，在按钮下面短暂提示。 */
    actionFailed: Boolean = false,
    buttons: @Composable () -> Unit,
) {
    val item = detail.item
    Column(
        modifier = modifier
            .padding(horizontal = KoiDimens.SafeAreaHorizontal)
            .fillMaxWidth(INFO_WIDTH_FRACTION),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // 单集上面一行是剧名和集号
        if (item.type == MediaType.EPISODE) {
            val eyebrow = joinWithDot(listOfNotNull(seriesTitle(item), episodeCode(item)))
            if (eyebrow.isNotEmpty()) {
                Text(
                    eyebrow,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        val title = if (item.type == MediaType.EPISODE) item.name else workTitle(item)
        // 单集的标志图是剧集的，这里的大字是这一集的名字
        val logo = rememberTitleLogo(item.logo.takeIf { item.type != MediaType.EPISODE })
        if (logo != null) {
            TitleLogoImage(logo, Alignment.BottomStart)
        } else {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        val names = listOfNotNull(title.takeIf { logo != null }, otherTitle(item, detail.originalTitle))
        if (names.isNotEmpty()) {
            Text(
                text = joinWithDot(names),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        listOfNotNull(metaLine(detail), progress).forEach {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (mediaBadges.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                mediaBadges.forEach { MediaBadge(it) }
            }
        }
        if (overview != null || reserveOverviewLines) {
            Overview(
                text = overview.orEmpty(),
                title = title,
                parts = overviewParts,
                modifier = overviewModifier,
                minLines = if (reserveOverviewLines) OVERVIEW_LINES else 1,
                maxLines = OVERVIEW_LINES,
            )
        }
        // 不加的话，从下面的列表按上键会落到离得最近的按钮（常常是“前往剧集”），而不是“播放”。
        // focusRestorer 只设置焦点属性，要配一个 focusGroup 才生效（LazyRow 自带，FlowRow 没有）
        // 按钮多时可以超出上面文字的宽度；一行放不下时（英文界面、界面调大）换行
        FlowRow(
            modifier = Modifier
                .padding(top = 8.dp)
                .wrapContentWidth(align = Alignment.Start, unbounded = true)
                .widthIn(max = screenWidth() - KoiDimens.SafeAreaHorizontal * 2)
                .loopsAround()
                .focusRestorer(buttonsEntry)
                .focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) { buttons() }
        if (actionFailed) {
            val failed = stringResource(R.string.detail_action_failed)
            Text(
                text = failed,
                modifier = Modifier.spokenNow(failed),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

private const val OVERVIEW_LINES = 4

/** 年份、片长、分级、评分、类型，用间隔号连起来。 */
@Composable
private fun metaLine(detail: ItemDetail): String? {
    val item = detail.item
    val year = item.productionYear
    val endYear = detail.endYear
    val premiere = detail.premiereDate?.takeIf { item.type != MediaType.SERIES }?.let { dateText(it) }
    val years = when {
        // 电影和单集写完整的日期，剧集写起止年份
        premiere != null -> premiere
        year == null -> null
        item.type != MediaType.SERIES -> year.toString()
        detail.continuing -> joinWithDot(listOf(year.toString(), stringResource(R.string.detail_continuing)))
        endYear != null && endYear != year -> stringResource(R.string.detail_years_range, year, endYear)
        else -> year.toString()
    }
    val facts = listOfNotNull(
        years,
        // 分段影片这里的时长只是第一段的，写段数
        if (detail.partCount > 1) {
            pluralStringResource(R.plurals.detail_parts, detail.partCount, detail.partCount)
        } else {
            item.runTimeMillis?.takeIf { item.type != MediaType.SERIES }?.let { durationText(it) }
        },
        detail.officialRating,
        detail.communityRating?.let { stringResource(UiR.string.ui_rating, it) },
        detail.criticRating?.let { stringResource(R.string.detail_critic_rating, it.roundToInt()) },
        detail.genres.take(3).joinToString(" / ").ifEmpty { null },
    )
    return joinWithDot(facts).ifEmpty { null }
}

@Composable
private fun MediaBadge(text: String) {
    Text(
        text = text,
        modifier = Modifier
            .border(BorderStroke(1.dp, MaterialTheme.colorScheme.border), RoundedCornerShape(4.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
