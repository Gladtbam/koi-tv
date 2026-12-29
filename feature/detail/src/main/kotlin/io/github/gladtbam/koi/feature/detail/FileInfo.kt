package io.github.gladtbam.koi.feature.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.model.DynamicRange
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.VideoStream
import io.github.gladtbam.koi.core.ui.ActionListItem
import io.github.gladtbam.koi.core.ui.MediaNumbers
import io.github.gladtbam.koi.core.ui.ScrollingPanel
import io.github.gladtbam.koi.core.ui.SidePanelDialog
import io.github.gladtbam.koi.core.ui.TrackText
import io.github.gladtbam.koi.core.ui.audioTrackText
import io.github.gladtbam.koi.core.ui.dynamicRangeLabel
import io.github.gladtbam.koi.core.ui.joinWithDot
import io.github.gladtbam.koi.core.ui.subtitleTrackText
import io.github.gladtbam.koi.core.ui.videoFormatLabel
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** 选中的版本的文件信息：一行写着封装、大小和码率，按下从右侧看视频和每条音轨、字幕的规格。 */
@Composable
internal fun FileInfoRow(version: MediaVersion, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    ActionListItem(
        onClick = { open = true },
        modifier = modifier,
        headlineContent = { Text(stringResource(R.string.detail_file_info), maxLines = 1) },
        trailingContent = { Text(fileSummary(version), maxLines = 1, overflow = TextOverflow.Ellipsis) },
    )
    if (open) FileInfoPanel(version, onDismiss = { open = false })
}

@Composable
private fun FileInfoPanel(version: MediaVersion, onDismiss: () -> Unit) {
    SidePanelDialog(title = stringResource(R.string.detail_file_info), onDismiss = onDismiss) {
        Column(modifier = Modifier.fillMaxSize().padding(top = KoiDimens.SafeAreaVertical, start = 8.dp, end = 8.dp)) {
            Text(
                text = stringResource(R.string.detail_file_info),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(start = 24.dp, top = 8.dp),
            )
            ScrollingPanel(modifier = Modifier.weight(1f), background = Color.Transparent) {
                Column(
                    modifier = Modifier.padding(bottom = KoiDimens.SafeAreaVertical),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    InfoBlock(
                        stringResource(R.string.detail_file),
                        listOf(TrackText(version.name, fileSummary(version).ifEmpty { null })),
                    )
                    version.video?.let { InfoBlock(stringResource(R.string.detail_video), listOf(videoText(it))) }
                    InfoBlock(stringResource(R.string.detail_audio), version.audioTracks.map { audioTrackText(it) })
                    InfoBlock(
                        stringResource(R.string.detail_subtitles),
                        version.subtitleTracks.map { subtitleTrackText(it) },
                    )
                }
            }
        }
    }
}

/** 一组：小标题，下面每项一行名字、一行规格。没有内容时不显示。 */
@Composable
private fun InfoBlock(title: String, rows: List<TrackText>) {
    if (rows.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(text = title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        rows.forEach { row ->
            Text(
                text = row.headline,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            row.supporting?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** 封装、大小和总码率，比如 MKV·1.37 GB·8.0 Mbps。 */
@Composable
private fun fileSummary(version: MediaVersion): String = joinWithDot(
    listOfNotNull(
        // 服务器对 MP4 这类会给“mov,mp4,m4a”
        version.container?.substringBefore(',')?.uppercase()?.ifEmpty { null },
        version.sizeBytes?.takeIf { it > 0 }?.let(MediaNumbers::size),
        version.bitrate?.takeIf { it > 0 }?.let(MediaNumbers::bitrate),
    ),
)

@Composable
private fun videoText(video: VideoStream): TrackText = TrackText(
    headline = listOfNotNull(videoFormatLabel(video.codec), video.profile?.ifBlank { null }).joinToString(" ")
        .ifEmpty { stringResource(R.string.detail_video) },
    supporting = joinWithDot(
        listOfNotNull(
            video.width?.let { width -> video.height?.let { height -> "$width×$height" } },
            video.frameRate?.takeIf { it > 0 }?.let { "${MediaNumbers.frameRate(it)} fps" },
            video.bitDepth?.let { stringResource(R.string.detail_bit_depth, it) },
            dynamicRangeLabel(video.dynamicRange) ?: "SDR".takeIf { video.dynamicRange != DynamicRange.UNKNOWN },
            stringResource(R.string.detail_interlaced).takeIf { video.interlaced },
        ),
    ),
)

/** 按界面语言写的日期，比如 2019年10月5日。 */
@Composable
internal fun dateText(date: LocalDate): String {
    val locale = LocalConfiguration.current.locales[0]
    val formatter = remember(locale) { DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(locale) }
    return date.format(formatter)
}
