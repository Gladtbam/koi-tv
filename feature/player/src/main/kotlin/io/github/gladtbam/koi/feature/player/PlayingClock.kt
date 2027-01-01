package io.github.gladtbam.koi.feature.player

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.model.LoadingDisplay
import io.github.gladtbam.koi.core.model.PlayingClock
import io.github.gladtbam.koi.core.ui.MediaNumbers
import io.github.gladtbam.koi.core.ui.clockFormat
import io.github.gladtbam.koi.core.ui.joinWithDot
import io.github.gladtbam.koi.core.ui.notSpoken
import io.github.gladtbam.koi.core.ui.rememberNow
import io.github.gladtbam.koi.player.engine.KoiPlayback
import io.github.gladtbam.koi.player.engine.loading
import java.util.Date
import java.util.TimeZone
import kotlinx.coroutines.delay

private const val MINUTE_MS = 60_000L
private const val HOUR_MS = 60 * MINUTE_MS

private const val CLOCK_TICK_MS = 1_000L

/** 整点报时显示这么久。 */
private const val ON_THE_HOUR_MS = 10_000L

/** 一直显示时每分钟挪一点，免得 OLED 屏幕留下残影。 */
private const val SHIFT_STEPS = 6
private val SHIFT = 2.dp

/**
 * 播放时右上角半透明的小时钟，下面是网速和缓冲（[loading]），和控制栏的时钟在同一个角落。[hidden] 是这个角落有别的内容。
 */
@Composable
internal fun BoxScope.PlayingCorner(
    clock: PlayingClock,
    loading: LoadingDisplay,
    playback: KoiPlayback,
    hidden: Boolean,
) {
    val showsLoading = loading == LoadingDisplay.ALWAYS
    if (hidden || (clock == PlayingClock.OFF && !showsLoading)) return
    val context = LocalContext.current
    val format = remember(context) { clockFormat(context) }
    val now = rememberNow(if (clock == PlayingClock.ON_THE_HOUR) ON_THE_HOUR_MS else MINUTE_MS)
    val showsClock =
        clock == PlayingClock.ALWAYS || (clock == PlayingClock.ON_THE_HOUR && isOnTheHour(now, TimeZone.getDefault()))
    Column(
        horizontalAlignment = Alignment.End,
        modifier = Modifier
            .align(Alignment.TopEnd)
            .padding(horizontal = KoiDimens.SafeAreaHorizontal, vertical = KoiDimens.SafeAreaVertical)
            .offset(x = -SHIFT * (now / MINUTE_MS % SHIFT_STEPS).toInt())
            .alpha(0.6f)
            .notSpoken(),
    ) {
        if (showsClock) Text(format.format(Date(now)), style = osdStyle(MaterialTheme.typography.titleLarge))
        if (showsLoading) LoadingLine(playback)
    }
}

/** 网速、缓冲了多长和丢了几帧，每秒更新。读屏不念。 */
@Composable
internal fun LoadingLine(playback: KoiPlayback) {
    val state by produceState(playback.loading(), playback) {
        while (true) {
            delay(CLOCK_TICK_MS)
            value = playback.loading()
        }
    }
    Text(
        text = joinWithDot(
            listOfNotNull(
                state.bytesPerSecond?.let(MediaNumbers::speed),
                stringResource(R.string.player_loading_buffered, (state.bufferedMillis / 1000).toInt()),
                stringResource(R.string.player_loading_dropped, state.droppedFrames),
            ),
        ),
        style = osdStyle(MaterialTheme.typography.bodyMedium),
        modifier = Modifier.notSpoken(),
    )
}

/** 整点刚过，还在报时的那几秒。有的时区和世界时差半小时，按当地时间算。 */
internal fun isOnTheHour(nowMillis: Long, zone: TimeZone): Boolean =
    Math.floorMod(nowMillis + zone.getOffset(nowMillis), HOUR_MS) < ON_THE_HOUR_MS

/** 右上角的时钟和“结束于”，[below] 写在下面。时间格式跟随系统的 12/24 小时设置。 */
@Composable
internal fun Clock(remainingMillis: Long?, speed: Float, sleepTimer: SleepTimer?, below: @Composable () -> Unit = {}) {
    val context = LocalContext.current
    val format = remember(context) { clockFormat(context) }
    val now = rememberNow(CLOCK_TICK_MS)
    Column(horizontalAlignment = Alignment.End) {
        Text(text = format.format(Date(now)), style = osdStyle(MaterialTheme.typography.headlineMedium))
        // 变速播放时在“结束于”前面写上速度，结束时间已经按速度算过；定了睡眠定时也写上
        val speedLabel = if (speed != 1f) speedText(speed) else null
        val sleepLabel = sleepTimer?.let { sleepTimerText(it, now) }
        val endsAtLabel = remainingMillis?.let {
            stringResource(R.string.player_ends_at, format.format(Date(OsdTime.endsAtMillis(now, it, speed))))
        }
        val labels = listOfNotNull(speedLabel, sleepLabel, endsAtLabel)
        if (labels.isNotEmpty()) {
            Text(
                text = joinWithDot(labels),
                style = osdStyle(MaterialTheme.typography.titleMedium),
                color = osdSecondaryColor(),
            )
        }
        below()
    }
}
