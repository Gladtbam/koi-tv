package io.github.gladtbam.koi.feature.detail

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.gladtbam.koi.core.model.ItemDetail
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.ui.clockFormat
import io.github.gladtbam.koi.core.ui.joinWithDot
import io.github.gladtbam.koi.core.ui.rememberNow
import java.time.Instant
import java.time.ZoneId
import java.util.Date

/** 现在开始看几点结束、上次什么时候看的，连成一行；都不知道时为 null。 */
@Composable
internal fun watchTimesText(detail: ItemDetail): String? {
    val item = detail.item
    // 没有能播放的文件时看不了
    val remaining = item.remainingMillis.takeIf { detail.partCount <= 1 && detail.versions.isNotEmpty() }
    val ends = remaining?.let {
        val resumes = item.resumePositionMillis != null
        stringResource(if (resumes) R.string.detail_ends_at_resumed else R.string.detail_ends_at, endTimeText(it))
    }
    return joinWithDot(listOfNotNull(ends, lastWatchedText(detail))).ifEmpty { null }
}

/** 现在看主按钮上的那一集 [episode]，几点结束；不知道片长时为 null。 */
@Composable
internal fun episodeEndText(episode: MediaItem?): String? =
    episode?.remainingMillis?.let { stringResource(R.string.detail_ends_at_episode, endTimeText(it)) }

/** 再看 [remainingMillis] 是几点，按系统的 12 或 24 小时制写，每分钟更新。 */
@Composable
private fun endTimeText(remainingMillis: Long): String {
    val context = LocalContext.current
    val ends = rememberNow(MINUTE_MS) + remainingMillis
    return remember(context, ends) { clockFormat(context).format(Date(ends)) }
}

@Composable
private fun lastWatchedText(detail: ItemDetail): String? {
    val watched = detail.lastWatched ?: return null
    val zone = ZoneId.systemDefault()
    val today = Instant.ofEpochMilli(rememberNow(MINUTE_MS)).atZone(zone).toLocalDate()
    return when (val date = watched.atZone(zone).toLocalDate()) {
        today -> stringResource(R.string.detail_last_watched_today)
        today.minusDays(1) -> stringResource(R.string.detail_last_watched_yesterday)
        else -> stringResource(R.string.detail_last_watched, dateText(date))
    }
}

/** 从头或者从上次的位置看，还要多久；不知道片长，或者分成几段、片长和位置都只是第一段的时为 null。 */
internal val MediaItem.remainingMillis: Long?
    get() = runTimeMillis?.takeUnless { inParts }?.let { it - (resumePositionMillis ?: 0) }?.takeIf { it > 0 }

/** 上次观看的时间。标为没看过以后，服务器可能还留着以前的日期，不算。 */
internal val ItemDetail.lastWatched: Instant?
    get() = lastPlayed?.takeIf { item.played || item.resumePositionMillis != null }

private const val MINUTE_MS = 60_000L
