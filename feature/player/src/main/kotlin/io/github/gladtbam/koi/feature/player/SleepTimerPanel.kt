package io.github.gladtbam.koi.feature.player

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import io.github.gladtbam.koi.core.ui.R as UiR

/** 右侧的睡眠定时面板。定着的那一项下面写还剩多久。放的是剧集（[isEpisode]）时才能选再播几集。 */
@Composable
internal fun SleepTimerPanel(
    timer: SleepTimer?,
    isEpisode: Boolean,
    onSelect: (SleepTimerOption) -> Unit,
    modifier: Modifier = Modifier,
) {
    val selected = SleepTimerOption.of(timer)
    val now = System.currentTimeMillis()
    SingleChoicePanel(
        title = stringResource(UiR.string.ui_control_sleep_timer),
        options = SleepTimerOption.entries.filter { isEpisode || it == selected || (it.moreEpisodes ?: 0) == 0 },
        selected = selected,
        onSelect = onSelect,
        headline = { option ->
            when {
                option.minutes != null ->
                    pluralStringResource(R.plurals.player_sleep_minutes, option.minutes, option.minutes)
                option.moreEpisodes == null -> stringResource(R.string.player_sleep_off)
                option.moreEpisodes == 0 -> stringResource(R.string.player_sleep_end_of_episode)
                else ->
                    pluralStringResource(R.plurals.player_sleep_more_episodes, option.moreEpisodes, option.moreEpisodes)
            }
        },
        modifier = modifier,
        supporting = { if (it == selected && timer != null) sleepTimerText(timer, now) else null },
    )
}

/** “25 分钟后停止”“本集结束后停止”“再播 2 集后停止”。 */
@Composable
internal fun sleepTimerText(timer: SleepTimer, nowMillis: Long): String = when (timer) {
    is SleepTimer.AfterEpisodes -> if (timer.more == 0) {
        stringResource(R.string.player_sleep_after_episode)
    } else {
        pluralStringResource(R.plurals.player_sleep_after_more_episodes, timer.more, timer.more)
    }
    is SleepTimer.At -> SleepTimers.minutesLeft(timer.endsAtMillis, nowMillis).let {
        pluralStringResource(R.plurals.player_sleep_left, it, it)
    }
}
