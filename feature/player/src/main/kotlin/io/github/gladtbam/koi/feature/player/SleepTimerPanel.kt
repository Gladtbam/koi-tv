package io.github.gladtbam.koi.feature.player

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource

/** 右侧的睡眠定时面板。定着的那一项下面写还剩多久。 */
@Composable
internal fun SleepTimerPanel(timer: SleepTimer?, onSelect: (SleepTimerOption) -> Unit, modifier: Modifier = Modifier) {
    val selected = SleepTimerOption.of(timer)
    val now = System.currentTimeMillis()
    SingleChoicePanel(
        title = stringResource(R.string.player_sleep_timer),
        options = SleepTimerOption.entries,
        selected = selected,
        onSelect = onSelect,
        headline = { option ->
            val minutes = option.minutes
            when {
                option == SleepTimerOption.OFF -> stringResource(R.string.player_sleep_off)
                option == SleepTimerOption.END_OF_EPISODE -> stringResource(R.string.player_sleep_end_of_episode)
                else -> pluralStringResource(R.plurals.player_sleep_minutes, minutes ?: 0, minutes ?: 0)
            }
        },
        modifier = modifier,
        supporting = { if (it == selected && timer != null) sleepTimerText(timer, now) else null },
    )
}

/** “25 分钟后停止”“本集结束后停止”。 */
@Composable
internal fun sleepTimerText(timer: SleepTimer, nowMillis: Long): String = when (timer) {
    SleepTimer.EndOfEpisode -> stringResource(R.string.player_sleep_after_episode)
    is SleepTimer.At -> SleepTimers.minutesLeft(timer.endsAtMillis, nowMillis).let {
        pluralStringResource(R.plurals.player_sleep_left, it, it)
    }
}
