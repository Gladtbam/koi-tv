package io.github.gladtbam.koi.feature.player

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.model.PlayingClock
import io.github.gladtbam.koi.core.ui.clockFormat
import io.github.gladtbam.koi.core.ui.notSpoken
import java.util.Date
import java.util.TimeZone
import kotlinx.coroutines.delay

private const val MINUTE_MS = 60_000L
private const val HOUR_MS = 60 * MINUTE_MS

/** 整点报时显示这么久。 */
private const val ON_THE_HOUR_MS = 10_000L

/** 一直显示时每分钟挪一点，免得 OLED 屏幕留下残影。 */
private const val SHIFT_STEPS = 6
private val SHIFT = 2.dp

/** 播放时右上角半透明的小时钟，和控制栏的时钟在同一个角落。[hidden] 是这个角落有别的内容。 */
@Composable
internal fun BoxScope.PlayingClockOverlay(clock: PlayingClock, hidden: Boolean) {
    if (clock == PlayingClock.OFF || hidden) return
    val context = LocalContext.current
    val format = remember(context) { clockFormat(context) }
    val now = rememberNow(if (clock == PlayingClock.ALWAYS) MINUTE_MS else ON_THE_HOUR_MS)
    if (clock == PlayingClock.ON_THE_HOUR && !isOnTheHour(now, TimeZone.getDefault())) return
    Text(
        text = format.format(Date(now)),
        style = osdStyle(MaterialTheme.typography.titleLarge),
        modifier = Modifier
            .align(Alignment.TopEnd)
            .padding(horizontal = KoiDimens.SafeAreaHorizontal, vertical = KoiDimens.SafeAreaVertical)
            .offset(x = -SHIFT * (now / MINUTE_MS % SHIFT_STEPS).toInt())
            .alpha(0.6f)
            .notSpoken(),
    )
}

/** 整点刚过，还在报时的那几秒。有的时区和世界时差半小时，按当地时间算。 */
internal fun isOnTheHour(nowMillis: Long, zone: TimeZone): Boolean =
    Math.floorMod(nowMillis + zone.getOffset(nowMillis), HOUR_MS) < ON_THE_HOUR_MS

/** 现在的时间（毫秒时间戳），每到 [tickMillis] 的整数倍更新一次。 */
@Composable
internal fun rememberNow(tickMillis: Long): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(tickMillis) {
        while (true) {
            delay(tickMillis - now % tickMillis)
            now = System.currentTimeMillis()
        }
    }
    return now
}
