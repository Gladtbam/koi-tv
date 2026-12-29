package io.github.gladtbam.koi.feature.library

import android.text.format.DateFormat
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.ui.ActionListItem
import io.github.gladtbam.koi.core.ui.NetworkImage
import io.github.gladtbam.koi.core.ui.joinWithDot
import io.github.gladtbam.koi.core.ui.workTitle
import java.time.LocalDate
import java.time.format.DateTimeFormatter

// 按日期分组的列表：播出日历和观看历史共用

/** 行里的内容离行边的距离。 */
internal val RowInset = 16.dp
private val ThumbWidth = 96.dp
private val ThumbHeight = 54.dp

/** [DateHeader] 在列表里的 key，不会和条目的重复。 */
internal fun dayKey(date: LocalDate) = "day/$date"

/** 一天的日期。[inset] 是离列表左边的距离，默认和行里的内容对齐。 */
@Composable
internal fun DateHeader(text: String, inset: Dp = RowInset) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = inset, top = 16.dp, bottom = 4.dp),
    )
}

/** 比如“今天 · 12月22日星期二”，不是今年的写上年份。日期按界面语言写，不能用系统默认语言。 */
@Composable
internal fun dateHeader(date: LocalDate, today: LocalDate, relative: String?): String {
    val locale = LocalConfiguration.current.locales[0]
    val skeleton = if (date.year == today.year || date > today) "MMMMdEEEE" else "yMMMMdEEEE"
    val formatter = remember(locale, skeleton) {
        DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, skeleton), locale)
    }
    return joinWithDot(listOfNotNull(relative, date.format(formatter)))
}

/** 一行一项：缩略图、剧名（没有剧名时是片名）、[supporting]，右边是 [trailing]。 */
@Composable
internal fun DatedItemRow(
    item: MediaItem,
    supporting: String,
    trailing: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
) {
    ActionListItem(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier,
        headlineContent = { Text(workTitle(item), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = supporting.ifEmpty { null }?.let {
            { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        },
        leadingContent = (item.thumb ?: item.backdrop)?.let { image ->
            {
                NetworkImage(
                    image,
                    modifier = Modifier.size(ThumbWidth, ThumbHeight).clip(MaterialTheme.shapes.extraSmall),
                )
            }
        },
        trailingContent = trailing?.let { { Text(it) } },
    )
}
