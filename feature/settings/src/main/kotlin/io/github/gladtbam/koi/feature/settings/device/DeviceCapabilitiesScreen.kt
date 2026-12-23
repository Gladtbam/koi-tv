package io.github.gladtbam.koi.feature.settings.device

import android.content.Context
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.ui.ScrollingPanel
import io.github.gladtbam.koi.core.ui.announced
import io.github.gladtbam.koi.core.ui.joinWithDot
import io.github.gladtbam.koi.core.ui.rememberAppVersionText
import io.github.gladtbam.koi.feature.settings.R
import io.github.gladtbam.koi.player.engine.DecoderKind
import io.github.gladtbam.koi.player.engine.DeviceCapabilities
import io.github.gladtbam.koi.player.engine.DeviceTier
import io.github.gladtbam.koi.player.engine.VideoCapability
import io.github.gladtbam.koi.player.engine.VideoFormat
import io.github.gladtbam.koi.player.engine.VideoLimit
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn

/** 每次打开都重新检测：可能刚换了电视或功放。 */
@HiltViewModel
class DeviceCapabilitiesViewModel @Inject constructor(
    @ApplicationContext context: Context,
    tier: DeviceTier,
) : ViewModel() {

    /** 检测完之前为 null。 */
    internal val capabilities: StateFlow<DeviceCapabilities?> = flow { emit(DeviceCapabilities.detect(context, tier)) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
}

/**
 * 设置里的“设备能力”：能解码哪些视频、屏幕支持哪些 HDR、能直通哪些音频，还有 Koi 判断的性能档位。
 * 尽量放进一屏，反馈问题时可以拍照发来。
 */
@Composable
fun DeviceCapabilitiesScreen(modifier: Modifier = Modifier, viewModel: DeviceCapabilitiesViewModel = hiltViewModel()) {
    val capabilities by viewModel.capabilities.collectAsStateWithLifecycle()
    DeviceCapabilitiesContent(capabilities, rememberAppVersionText(), modifier)
}

@Composable
private fun DeviceCapabilitiesContent(capabilities: DeviceCapabilities?, appVersion: String, modifier: Modifier = Modifier) {
    Surface(modifier = modifier.fillMaxSize().announced(stringResource(R.string.device_title))) {
        Column(
            modifier = Modifier.padding(horizontal = KoiDimens.SafeAreaHorizontal, vertical = KoiDimens.SafeAreaVertical),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(text = stringResource(R.string.device_title), style = MaterialTheme.typography.headlineMedium)
            Text(
                text = stringResource(if (capabilities == null) R.string.device_detecting else R.string.device_intro),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (capabilities != null) {
                ScrollingPanel(
                    Modifier
                        .padding(top = 8.dp)
                        .weight(1f)
                        .fillMaxWidth(),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(32.dp)) {
                        Section(stringResource(R.string.device_video), VideoLabelWidth, Modifier.weight(1f), capabilities.videoRows())
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Section(stringResource(R.string.device_device), LabelWidth, rows = capabilities.deviceRows(appVersion))
                            Section(stringResource(R.string.device_screen), LabelWidth, rows = capabilities.screenRows())
                            Section(stringResource(R.string.device_audio), LabelWidth, rows = capabilities.audioRows())
                        }
                    }
                }
            }
        }
    }
}

private val VideoLabelWidth = 100.dp
private val LabelWidth = 96.dp

/** 一组名称和值。 */
@Composable
private fun Section(title: String, labelWidth: Dp, modifier: Modifier = Modifier, rows: List<Pair<String, String>>) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(text = title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        rows.forEach { (label, value) ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = label,
                    modifier = Modifier.width(labelWidth),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(text = value, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun DeviceCapabilities.videoRows(): List<Pair<String, String>> = videos.map { video ->
    val name = if (video.format.tenBit) stringResource(R.string.device_ten_bit, video.format.label) else video.format.label
    val limit = video.limit
    val decoder = video.decoder
    name to if (limit == null || decoder == null) {
        stringResource(
            if (video.format == VideoFormat.DOLBY_VISION) R.string.device_dolby_vision_unsupported else R.string.device_needs_transcode,
        )
    } else {
        joinWithDot(
            listOf(
                stringResource(R.string.device_limit, limit.label, limit.frameRate),
                stringResource(
                    when (decoder) {
                        DecoderKind.HARDWARE -> R.string.device_decoder_hardware
                        DecoderKind.SOFTWARE -> R.string.device_decoder_system
                        DecoderKind.FFMPEG -> R.string.device_decoder_ffmpeg
                    },
                ),
            ),
        )
    }
}

@Composable
private fun DeviceCapabilities.deviceRows(appVersion: String): List<Pair<String, String>> = listOf(
    stringResource(R.string.device_model) to "${Build.MANUFACTURER} ${Build.MODEL}",
    stringResource(R.string.device_system) to
        joinWithDot(listOf(stringResource(R.string.device_android, Build.VERSION.RELEASE), Build.SUPPORTED_ABIS.first())),
    stringResource(R.string.device_memory) to "${gibibytes(memoryBytes)} GB",
    stringResource(R.string.device_tier) to stringResource(
        when (tier) {
            DeviceTier.HIGH -> R.string.device_tier_high
            DeviceTier.MID -> R.string.device_tier_mid
            DeviceTier.LOW -> R.string.device_tier_low
        },
    ),
    stringResource(R.string.device_app_version) to appVersion,
)

@Composable
private fun DeviceCapabilities.screenRows(): List<Pair<String, String>> {
    val separator = stringResource(R.string.device_list_separator)
    return listOf(
        stringResource(R.string.device_resolution) to
            (screen?.let { "${it.width}×${it.height}" } ?: stringResource(R.string.device_unknown)),
        stringResource(R.string.device_refresh_rate) to
            (refreshRates.joinToString(separator) { refreshRate(it) }.ifEmpty { null }?.let { "$it Hz" } ?: stringResource(R.string.device_unknown)),
        "HDR" to hdr.joinToString(separator).ifEmpty { stringResource(R.string.device_unsupported) },
    )
}

@Composable
private fun DeviceCapabilities.audioRows(): List<Pair<String, String>> = listOf(
    stringResource(R.string.device_passthrough) to
        passthrough.joinToString(stringResource(R.string.device_list_separator)).ifEmpty { stringResource(R.string.device_unsupported) },
    stringResource(R.string.device_pcm_channels) to stringResource(R.string.device_up_to, maxPcmChannels),
)

/** 系统报告的内存，保留一位小数，单位 GB。 */
internal fun gibibytes(bytes: Long): String = ONE_DECIMAL.format(bytes / (1024.0 * 1024 * 1024))

/** 刷新率最多两位小数：“60”“59.94”。 */
internal fun refreshRate(hz: Float): String = TWO_DECIMALS.format(hz)

private val ONE_DECIMAL = DecimalFormat("0.0", DecimalFormatSymbols(Locale.ROOT))
private val TWO_DECIMALS = DecimalFormat("0.##", DecimalFormatSymbols(Locale.ROOT))

@Preview(device = "id:tv_1080p")
@Composable
private fun DeviceCapabilitiesPreview() {
    KoiTheme {
        DeviceCapabilitiesContent(
            capabilities = DeviceCapabilities(
                tier = DeviceTier.LOW,
                memoryBytes = 1_900_000_000,
                screen = DeviceCapabilities.ScreenMode(3840, 2160),
                refreshRates = listOf(23.976f, 50f, 60f),
                hdr = listOf("HDR10", "HLG"),
                videos = listOf(
                    VideoCapability(VideoFormat.H264, VideoLimit.UHD_30, DecoderKind.HARDWARE),
                    VideoCapability(VideoFormat.H264_10, VideoLimit.FULL_HD_30, DecoderKind.FFMPEG),
                    VideoCapability(VideoFormat.AV1, null, null),
                ),
                passthrough = listOf("AC-3", "E-AC-3"),
                maxPcmChannels = 8,
            ),
            appVersion = "0.15.0 · 64 位",
        )
    }
}
