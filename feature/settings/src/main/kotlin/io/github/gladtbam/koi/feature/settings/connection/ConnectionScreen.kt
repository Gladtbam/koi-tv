package io.github.gladtbam.koi.feature.settings.connection

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.data.ConnectionResult
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.WifiLink
import io.github.gladtbam.koi.core.ui.MediaNumbers
import io.github.gladtbam.koi.core.ui.announced
import io.github.gladtbam.koi.core.ui.joinWithDot
import io.github.gladtbam.koi.core.ui.spokenList
import io.github.gladtbam.koi.core.ui.spokenNow
import io.github.gladtbam.koi.core.ui.tryRequestFocus
import io.github.gladtbam.koi.core.ui.wifiAdviceText
import io.github.gladtbam.koi.core.ui.wifiLink
import io.github.gladtbam.koi.core.ui.wifiSignalText
import io.github.gladtbam.koi.feature.settings.InfoSection
import io.github.gladtbam.koi.feature.settings.R
import kotlinx.coroutines.delay

/** 设置里的“连接和测速”：正在用的服务器地址、延迟和网速，以及这个网速够不够直接播放常见的原画。 */
@Composable
fun ConnectionScreen(modifier: Modifier = Modifier, viewModel: ConnectionViewModel = hiltViewModel()) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    ConnectionContent(uiState, viewModel::start, modifier)
}

@Composable
private fun ConnectionContent(uiState: ConnectionUiState, onRetest: () -> Unit, modifier: Modifier = Modifier) {
    val buttonFocus = remember { FocusRequester() }
    // 打开页面时就在测，不念“正在测速”，免得打断标题
    var retested by remember { mutableStateOf(false) }
    // 同步来的、到点切换的主题可能在这时换上，页面重新挂上去，焦点会丢
    LaunchedEffect(KoiTheme.style) {
        withFrameNanos { }
        buttonFocus.tryRequestFocus()
    }
    val context = LocalContext.current
    // 边挪位置边看信号变没变
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val wifi by produceState(wifiLink(context), lifecycle) {
        // 按主页键离开后不再看
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                value = wifiLink(context)
                delay(WIFI_REFRESH_MS)
            }
        }
    }
    val advice = wifi?.takeIf { uiState.slow }?.advice(uiState.result.bitsPerSecond)?.let { wifiAdviceText(it) }
    val latency = uiState.result.latencyMillis?.let { stringResource(R.string.connection_latency_value, it) }
    val speed = uiState.result.bitsPerSecond?.let { MediaNumbers.bitrate(it) }
    val originals = uiState.result.bitsPerSecond?.let { bandwidth ->
        TypicalOriginal.entries.map { "${originalName(it)} ${playabilityText(it, bandwidth)}" }
    }
    val status = when {
        uiState.testing -> stringResource(R.string.connection_testing)
        uiState.failed -> stringResource(R.string.connection_failed)
        else -> stringResource(R.string.connection_intro)
    }
    Surface(modifier = modifier.fillMaxSize().announced(stringResource(R.string.settings_connection))) {
        Column(
            modifier = Modifier.padding(
                horizontal = KoiDimens.SafeAreaHorizontal,
                vertical = KoiDimens.SafeAreaVertical,
            ),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(R.string.settings_connection),
                    style = MaterialTheme.typography.headlineMedium,
                )
                Text(
                    text = status,
                    // 测完后念出结果
                    modifier = Modifier.spokenNow(
                        when {
                            uiState.testing && !retested -> null
                            uiState.testing || uiState.failed -> status
                            else -> spokenList(
                                "${stringResource(R.string.connection_latency)} $latency",
                                "${stringResource(R.string.connection_speed)} $speed",
                                *originals.orEmpty().toTypedArray(),
                                advice,
                            )
                        },
                    ),
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (uiState.failed) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(32.dp)) {
                InfoSection(
                    title = stringResource(R.string.connection_section),
                    labelWidth = ConnectionLabelWidth,
                    modifier = Modifier.weight(1f),
                    rows = connectionRows(uiState, wifi, latency, speed),
                )
                InfoSection(
                    title = stringResource(R.string.connection_originals),
                    labelWidth = OriginalLabelWidth,
                    modifier = Modifier.weight(1f),
                    rows = TypicalOriginal.entries.map { originalName(it) to originalText(it, uiState) },
                )
            }
            if (advice != null) Text(advice, style = MaterialTheme.typography.bodyLarge)
            // 正在测时也能停在上面，按了没有反应
            Button(
                onClick = {
                    retested = true
                    onRetest()
                },
                modifier = Modifier.focusRequester(buttonFocus),
            ) {
                Text(stringResource(R.string.connection_retest))
            }
        }
    }
}

private const val WIFI_REFRESH_MS = 2_000L

private val ConnectionLabelWidth = 72.dp
private val OriginalLabelWidth = 128.dp

@Composable
private fun connectionRows(
    uiState: ConnectionUiState,
    wifi: WifiLink?,
    latency: String?,
    speed: String?,
): List<Pair<String, String>> {
    val context = LocalContext.current
    // 重新测时顺便看看换了网络没有
    val network = remember(uiState.testing) { networkName(context) }
    val pending = if (uiState.testing) "…" else "–"
    return listOfNotNull(
        uiState.server?.let {
            stringResource(R.string.connection_server) to joinWithDot(
                listOf(it.name, "${it.type.productName} ${it.version}"),
            )
        },
        uiState.server?.let { stringResource(R.string.connection_address) to it.baseUrl },
        stringResource(R.string.connection_network) to joinWithDot(
            listOfNotNull(stringResource(network), wifi?.band?.label, wifi?.megabitsPerSecond?.let { "$it Mbps" }),
        ),
        wifi?.signal?.let {
            stringResource(R.string.connection_signal) to
                joinWithDot(listOf(wifiSignalText(it), stringResource(R.string.connection_dbm, wifi.signalDbm ?: 0)))
        },
        stringResource(R.string.connection_latency) to (latency ?: pending),
        stringResource(R.string.connection_speed) to (speed ?: pending),
    )
}

@Composable
private fun originalName(original: TypicalOriginal): String = stringResource(
    when (original) {
        TypicalOriginal.P1080 -> R.string.connection_1080p
        TypicalOriginal.P1080_BLURAY -> R.string.connection_1080p_bluray
        TypicalOriginal.P2160 -> R.string.connection_4k
        TypicalOriginal.P2160_BLURAY -> R.string.connection_4k_bluray
    },
)

/** “流畅·约 10 Mbps”；还没有网速时只写码率。 */
@Composable
private fun originalText(original: TypicalOriginal, uiState: ConnectionUiState): String {
    val bitrate = stringResource(R.string.connection_about, "${original.bitsPerSecond / 1_000_000} Mbps")
    val bandwidth = uiState.result.bitsPerSecond ?: return bitrate
    return joinWithDot(listOf(playabilityText(original, bandwidth), bitrate))
}

@Composable
private fun playabilityText(original: TypicalOriginal, bandwidth: Long): String = stringResource(
    when (Playability.of(original, bandwidth)) {
        Playability.SMOOTH -> R.string.connection_smooth
        Playability.MAY_STUTTER -> R.string.connection_may_stutter
        Playability.TOO_SLOW -> R.string.connection_too_slow
    },
)

private fun networkName(context: Context): Int {
    val manager = context.getSystemService(ConnectivityManager::class.java)
    val capabilities = manager.getNetworkCapabilities(manager.activeNetwork)
    return when {
        capabilities == null -> R.string.connection_no_network
        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> R.string.connection_ethernet
        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> R.string.connection_wifi
        else -> R.string.connection_other_network
    }
}

@Preview(device = "id:tv_1080p")
@Composable
private fun ConnectionPreview() {
    KoiTheme {
        ConnectionContent(
            ConnectionUiState(
                server = ServerInfo("id", "NAS", "10.11.0", ServerType.JELLYFIN, "http://192.168.1.2:8096"),
                testing = false,
                result = ConnectionResult(latencyMillis = 4, bitsPerSecond = 48_000_000),
            ),
            onRetest = {},
        )
    }
}
