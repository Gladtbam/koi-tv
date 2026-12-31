package io.github.gladtbam.koi.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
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
    val format = remember(context) { clockFormat(context) }
    Text(
        text = format.format(Date(rememberNow(MINUTE_MS))),
        modifier = modifier,
        style = MaterialTheme.typography.titleLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
    )
}

/** 现在的时间（毫秒时间戳），每到 [tickMillis] 的整数倍更新一次。 */
@Composable
fun rememberNow(tickMillis: Long): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(tickMillis) {
        while (true) {
            delay(tickMillis - now % tickMillis)
            now = System.currentTimeMillis()
        }
    }
    return now
}
