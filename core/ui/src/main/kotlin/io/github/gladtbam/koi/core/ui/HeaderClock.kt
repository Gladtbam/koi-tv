package io.github.gladtbam.koi.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import java.util.Date
import kotlinx.coroutines.delay

private const val MINUTE_MS = 60_000L

/** 首页和媒体库标题那一行最右边的时间，在设置里关掉时不显示。 */
@Composable
fun HeaderClock(modifier: Modifier = Modifier) {
    if (!LocalInterfaceEffects.current.headerClock) return
    val context = LocalContext.current
    val now = rememberNow(MINUTE_MS)
    Text(
        // 开机后系统才对好时区、改了 12 或 24 小时制，下一分钟就按新的写
        text = remember(context, now) { clockFormat(context).format(Date(now)) },
        modifier = modifier,
        // 首页右上角的背景图没有压暗，文字外面加一圈底色，图再亮也看得清
        style = MaterialTheme.typography.titleLarge.copy(
            shadow = Shadow(
                MaterialTheme.colorScheme.background,
                blurRadius = with(LocalDensity.current) { 6.dp.toPx() },
            ),
        ),
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
    )
}

/** 现在的时间（毫秒时间戳），每到 [tickMillis] 的整数倍更新一次。待机时停下来，回来马上换成现在的。 */
@Composable
fun rememberNow(tickMillis: Long): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner, tickMillis) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                now = System.currentTimeMillis()
                delay(tickMillis - now % tickMillis)
            }
        }
    }
    return now
}
