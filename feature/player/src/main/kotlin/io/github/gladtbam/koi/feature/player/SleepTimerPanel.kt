package io.github.gladtbam.koi.feature.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.ui.TrackListItem
import io.github.gladtbam.koi.core.ui.tryRequestFocus

private val SleepTimerPanelWidth = 360.dp

/** 右侧的睡眠定时面板。选了马上生效，面板不收起，返回键收起。定着的那一项下面写还剩多久。 */
@Composable
internal fun SleepTimerPanel(
    timer: SleepTimer?,
    onSelect: (SleepTimerOption) -> Unit,
    modifier: Modifier = Modifier,
) {
    val selectedFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        selectedFocus.tryRequestFocus()
    }
    val selected = SleepTimerOption.of(timer)
    val now = System.currentTimeMillis()
    LazyColumn(
        modifier = modifier
            .fillMaxHeight()
            .width(SleepTimerPanelWidth)
            .background(KoiTheme.colors.playerSidePanel),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = KoiDimens.SafeAreaVertical),
    ) {
        item(key = "title") { SectionTitle(stringResource(R.string.player_sleep_timer)) }
        items(SleepTimerOption.entries, key = { it.name }) { option ->
            val minutes = option.minutes
            TrackListItem(
                headline = when {
                    option == SleepTimerOption.OFF -> stringResource(R.string.player_sleep_off)
                    option == SleepTimerOption.END_OF_EPISODE -> stringResource(R.string.player_sleep_end_of_episode)
                    else -> pluralStringResource(R.plurals.player_sleep_minutes, minutes ?: 0, minutes ?: 0)
                },
                supporting = if (option == selected && timer != null) sleepTimerText(timer, now) else null,
                selected = option == selected,
                onClick = { onSelect(option) },
                modifier = if (option == selected) Modifier.focusRequester(selectedFocus) else Modifier,
            )
        }
    }
}

/** “25 分钟后停止”“本集结束后停止”。 */
@Composable
internal fun sleepTimerText(timer: SleepTimer, nowMillis: Long): String = when (timer) {
    SleepTimer.EndOfEpisode -> stringResource(R.string.player_sleep_after_episode)
    is SleepTimer.At -> SleepTimers.minutesLeft(timer.endsAtMillis, nowMillis).let {
        pluralStringResource(R.plurals.player_sleep_left, it, it)
    }
}
