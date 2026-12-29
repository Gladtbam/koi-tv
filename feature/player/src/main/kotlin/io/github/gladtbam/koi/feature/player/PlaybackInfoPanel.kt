package io.github.gladtbam.koi.feature.player

import android.content.res.Resources
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.LocalTextStyle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.blocksPointer
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.designsystem.theme.withoutShadowOnDarkContent
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.ui.MediaNumbers
import io.github.gladtbam.koi.core.ui.episodeCode
import io.github.gladtbam.koi.core.ui.joinWithDot
import io.github.gladtbam.koi.core.ui.positionText
import io.github.gladtbam.koi.core.ui.rememberAppVersionText
import io.github.gladtbam.koi.core.ui.spokenWhenChanged
import io.github.gladtbam.koi.core.ui.tryRequestFocus
import io.github.gladtbam.koi.player.engine.AudioDecoding
import io.github.gladtbam.koi.player.engine.AudioDiagnostics
import io.github.gladtbam.koi.player.engine.DecoderInfo
import io.github.gladtbam.koi.player.engine.DecoderKind
import io.github.gladtbam.koi.player.engine.DeviceTier
import io.github.gladtbam.koi.player.engine.DiagnosticsSnapshot
import io.github.gladtbam.koi.player.engine.FontSubstitution
import io.github.gladtbam.koi.player.engine.HdrConversion
import io.github.gladtbam.koi.player.engine.PlaybackDiagnostics
import io.github.gladtbam.koi.player.engine.SubtitleDiagnostics
import io.github.gladtbam.koi.player.engine.SubtitleRenderer
import io.github.gladtbam.koi.player.engine.VideoDiagnostics
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val PanelWidth = 640.dp

/** 按一次上下键滚动多少。 */
private val SCROLL_STEP = 80.dp

/** 浮层上最多列出几个用了替代字体的字体，其余的写在诊断报告里。 */
private const val PANEL_FONT_ROWS = 3

/** 浮层打开时多久刷新一次。 */
private const val REFRESH_MS = 1_000L

/**
 * 左侧的播放信息：播放方式、解码器、音频输出、字幕渲染和替代字体、屏幕刷新率、设备。
 * 打开时每秒刷新一次；可以把这些信息作为诊断报告传到服务器的日志里。返回键收起。
 */
@Composable
internal fun PlaybackInfoPanel(
    state: PlayerUiState.Ready,
    diagnostics: PlaybackDiagnostics,
    onUpload: (report: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val view = LocalView.current
    val resources = LocalResources.current
    val appVersion = rememberAppVersionText()
    val text = remember(resources, appVersion) { PlaybackInfoText(resources, appVersion) }
    var snapshot by remember(diagnostics) { mutableStateOf(diagnostics.snapshot()) }
    var screen by remember { mutableStateOf(view.display?.mode?.toSpec()) }
    LaunchedEffect(diagnostics) {
        while (true) {
            delay(REFRESH_MS)
            snapshot = diagnostics.snapshot()
            screen = view.display?.mode?.toSpec()
        }
    }
    val uploadFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        uploadFocus.tryRequestFocus()
    }
    val sections = text.sections(state, snapshot, screen, maxFontRows = PANEL_FONT_ROWS)
    val item = state.item
    val itemName = if (item.type == MediaType.EPISODE && item.seriesName != null) {
        listOfNotNull(item.seriesName, episodeCode(item), item.name).joinToString(" ")
    } else {
        item.name
    }

    // 界面调大后可能放不下：焦点一直在上传按钮上，上下键用来滚动
    val scrollState = rememberScrollState()
    val scope = rememberCoroutineScope()
    val scrollStep = with(LocalDensity.current) { SCROLL_STEP.toPx() }
    Column(
        modifier = modifier
            .onPreviewKeyEvent { event ->
                val step = when (event.key) {
                    Key.DirectionDown -> scrollStep
                    Key.DirectionUp -> -scrollStep
                    else -> return@onPreviewKeyEvent false
                }
                if (event.type == KeyEventType.KeyDown) scope.launch { scrollState.animateScrollBy(step) }
                true
            }
            .fillMaxHeight()
            .width(PanelWidth)
            .blocksPointer()
            .background(KoiTheme.colors.playerSidePanel)
            .padding(horizontal = 24.dp, vertical = KoiDimens.SafeAreaVertical),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(text = stringResource(R.string.player_info), style = MaterialTheme.typography.titleLarge)
        Row(
            modifier = Modifier.weight(1f).verticalScroll(scrollState),
            horizontalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            // 左边是片子本身，右边是字幕、显示和设备
            sections.chunked((sections.size + 1) / 2).forEach { column ->
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    column.forEach { InfoBlock(it) }
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            // 上传中也不禁用按钮：禁用后焦点会跑出浮层，重复按由 ViewModel 忽略
            Button(
                onClick = { onUpload(text.report(state, itemName, diagnostics.snapshot(), screen)) },
                modifier = Modifier.focusRequester(uploadFocus)
                    .spokenWhenChanged(uploadStatus(state.diagnosticsUpload)),
            ) {
                Text(
                    stringResource(R.string.player_info_upload),
                    style = LocalTextStyle.current.withoutShadowOnDarkContent(),
                )
            }
            uploadStatus(state.diagnosticsUpload)?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = KoiTheme.colors.playerTextSecondary,
                )
            }
        }
    }
}

@Composable
private fun InfoBlock(section: InfoSection) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = section.title,
            style = MaterialTheme.typography.titleSmall,
            color = KoiTheme.colors.playerTextSecondary,
        )
        section.rows.forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = row.label,
                    style = MaterialTheme.typography.bodySmall,
                    color = KoiTheme.colors.playerTextSecondary,
                    modifier = Modifier.width(dimensionResource(R.dimen.player_info_label_width)),
                )
                Text(text = row.value, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun uploadStatus(upload: DiagnosticsUpload): String? = when (upload) {
    DiagnosticsUpload.Idle -> null
    DiagnosticsUpload.Uploading -> stringResource(R.string.player_info_uploading)
    is DiagnosticsUpload.Done -> stringResource(R.string.player_info_uploaded, upload.fileName)
    is DiagnosticsUpload.Failed -> stringResource(
        when (upload.error) {
            ServerError.CLIENT_LOG_DISABLED -> R.string.player_info_upload_disabled
            ServerError.NOT_SUPPORTED -> R.string.player_info_upload_unsupported
            else -> R.string.player_info_upload_failed
        },
    )
}

/** 把播放信息排成浮层和诊断报告里的文字。 */
internal class PlaybackInfoText(private val resources: Resources, private val appVersion: String) {

    private fun s(id: Int, vararg args: Any): String = resources.getString(id, *args)

    private fun List<String>.dotted(): String = resources.joinWithDot(this)

    /** [maxFontRows] 限制列出的替代字体数，null 时全部列出。 */
    fun sections(
        state: PlayerUiState.Ready,
        snapshot: DiagnosticsSnapshot,
        screen: DisplayModeSpec?,
        maxFontRows: Int?,
    ): List<InfoSection> = listOf(
        InfoSection(s(R.string.player_info_section_playback), playbackRows(state, snapshot)),
        InfoSection(s(R.string.player_info_section_video), videoRows(snapshot.video)),
        InfoSection(s(R.string.player_info_section_audio), audioRows(state, snapshot.audio)),
        InfoSection(s(R.string.player_info_section_subtitle), subtitleRows(state, snapshot, maxFontRows)),
        InfoSection(s(R.string.player_info_section_display), displayRows(state, screen, snapshot.displayHdr)),
        InfoSection(s(R.string.player_info_section_device), deviceRows(snapshot.deviceTier)),
    )

    /** 按界面语言的格式写现在的时间。 */
    private fun reportTime(): String =
        DateFormat.getDateTimeInstance(DateFormat.DEFAULT, DateFormat.DEFAULT, resources.configuration.locales[0])
            .format(Date())

    /** 诊断报告：时间、条目，再加上全部播放信息（替代字体全部列出）。 */
    fun report(
        state: PlayerUiState.Ready,
        itemName: String,
        snapshot: DiagnosticsSnapshot,
        screen: DisplayModeSpec?,
    ): String {
        val header = listOf(
            InfoRow(s(R.string.player_info_report_time), reportTime()),
            InfoRow(s(R.string.player_info_report_item), itemName),
            InfoRow(s(R.string.player_info_report_item_id), state.item.id),
        )
        return PlaybackInfoFormat.report(
            title = s(R.string.player_info_report_title),
            header = header,
            sections = sections(state, snapshot, screen, maxFontRows = null),
            separator = s(R.string.player_info_report_separator),
        )
    }

    private fun playbackRows(state: PlayerUiState.Ready, snapshot: DiagnosticsSnapshot): List<InfoRow> = listOfNotNull(
        InfoRow(s(R.string.player_info_method), methodText(state.serverStream)),
        state.version?.let { InfoRow(s(R.string.player_info_file), fileText(it)) },
        InfoRow(
            s(R.string.player_info_buffer),
            listOfNotNull(
                s(R.string.player_info_seconds, (snapshot.bufferedMs / 1000).toInt()),
                snapshot.storedMs.takeIf { it >= 1000 }?.let { s(R.string.player_info_stored, positionText(it)) },
                state.bandwidth?.let { s(R.string.player_info_bandwidth_value, MediaNumbers.bitrate(it)) },
                snapshot.connections.takeIf { it > 1 }?.let {
                    resources.getQuantityString(R.plurals.player_info_connections, it, it)
                },
            ).dotted(),
        ),
    )

    private fun methodText(stream: ServerStreamInfo?): String {
        if (stream == null) return s(R.string.player_info_direct_play)
        val method = s(if (stream.remux) R.string.player_server_remux else R.string.player_server_transcode)
        return listOf(method, s(stream.reason.textRes())).dotted()
    }

    private fun fileText(version: MediaVersion): String = listOfNotNull(
        version.container?.uppercase(),
        version.sizeBytes?.let(MediaNumbers::size),
        version.bitrate?.let(MediaNumbers::bitrate),
    ).dotted().ifEmpty { s(R.string.player_info_unknown) }

    private fun videoRows(video: VideoDiagnostics?): List<InfoRow> {
        if (video == null) return listOf(InfoRow(s(R.string.player_info_format), s(R.string.player_info_preparing)))
        val format = listOfNotNull(
            video.codec,
            "${video.width}×${video.height}",
            video.bitDepth?.let { s(R.string.player_info_bit_depth, it) },
            video.frameRate?.let { "${MediaNumbers.frameRate(it)} fps" },
            video.hdr,
        ).dotted()
        return listOfNotNull(
            InfoRow(s(R.string.player_info_format), format),
            InfoRow(
                s(R.string.player_info_decoder),
                video.decoder?.let(::decoderText) ?: s(R.string.player_info_preparing),
            ),
            video.hdrConversion?.let { conversion ->
                InfoRow(
                    s(R.string.player_info_hdr_conversion),
                    s(if (video.decoder == null) R.string.player_info_preparing else conversion.textRes()),
                )
            },
            InfoRow(
                s(R.string.player_info_dropped),
                s(R.string.player_info_dropped_value, video.droppedFrames, video.renderedFrames),
            ),
        )
    }

    private fun HdrConversion.textRes(): Int = when (this) {
        HdrConversion.CONVERTED -> R.string.player_info_hdr_converted
        HdrConversion.AVAILABLE -> R.string.player_info_hdr_available
        HdrConversion.UNSUPPORTED -> R.string.player_info_hdr_unsupported
        HdrConversion.SYSTEM_TOO_OLD -> R.string.player_info_hdr_system_too_old
        HdrConversion.UNKNOWN -> R.string.player_info_hdr_unknown
    }

    private fun audioRows(state: PlayerUiState.Ready, audio: AudioDiagnostics?): List<InfoRow> {
        if (audio == null) return listOf(InfoRow(s(R.string.player_info_format), s(R.string.player_info_preparing)))
        val format = listOfNotNull(
            audio.codec,
            audio.channels?.let(::channelsText),
            audio.sampleRate?.let(MediaNumbers::sampleRate),
        ).dotted()
        val decoding = when (val decoding = audio.decoding) {
            AudioDecoding.Passthrough -> s(R.string.player_info_passthrough)
            AudioDecoding.NotNeeded -> s(R.string.player_info_no_decoding)
            is AudioDecoding.Decoder -> decoderText(decoding.info)
            AudioDecoding.Unknown -> s(R.string.player_info_preparing)
        }
        val output = audio.output?.let {
            when {
                it.passthrough -> s(R.string.player_info_passthrough_output, it.encoding)
                it.reencoded -> s(R.string.player_info_reencoded_output, it.encoding)
                else -> listOf(it.encoding, channelsText(it.channels), MediaNumbers.sampleRate(it.sampleRate)).dotted()
            }
        } ?: s(R.string.player_info_preparing)
        return listOfNotNull(
            InfoRow(s(R.string.player_info_format), format),
            InfoRow(s(R.string.player_info_decoder), decoding),
            InfoRow(s(R.string.player_info_output), output),
            audio.leveledDb?.let { InfoRow(s(R.string.player_info_leveling), PlaybackInfoFormat.decibels(it)) },
            state.audioDelayMillis.takeIf { it != 0L }?.let {
                InfoRow(s(R.string.player_audio_sync), s(R.string.player_delay_value, formatAudioDelay(it)))
            },
        )
    }

    private fun subtitleRows(
        state: PlayerUiState.Ready,
        snapshot: DiagnosticsSnapshot,
        maxFontRows: Int?,
    ): List<InfoRow> {
        val subtitle = snapshot.subtitle
        val rows = mutableListOf<InfoRow>()
        rows += InfoRow(
            s(R.string.player_info_format),
            subtitle?.let(::subtitleText) ?: s(R.string.player_info_subtitle_off),
        )
        val timing = state.subtitleTiming
        if (timing.delayMillis != 0L) {
            rows += InfoRow(
                s(R.string.player_subtitle_delay),
                s(R.string.player_delay_value, formatSubtitleDelay(timing.delayMillis)),
            )
        }
        if (timing.driftPpm != 0) {
            rows += InfoRow(
                s(R.string.player_info_drift),
                s(R.string.player_drift_value, formatSubtitleDelay(timing.driftMillisPerHour)),
            )
        }
        if (subtitle?.renderer == SubtitleRenderer.LIBASS) {
            rows += InfoRow(
                s(R.string.player_info_render_size),
                subtitle.renderSize?.let { "${it.width}×${it.height}" } ?: s(R.string.player_info_preparing),
            )
            rows += InfoRow(s(R.string.player_info_level), levelText(subtitle.level))
            rows += InfoRow(
                s(R.string.player_info_frames),
                s(
                    R.string.player_info_frames_value,
                    subtitle.presentedFrames,
                    subtitle.lateFrames,
                    subtitle.missedFrames,
                ),
            )
        }
        val fonts = snapshot.fontSubstitutions
        // 替代字体只和 libass 有关；之前显示过 ASS 字幕、现在换成别的，也照样列出用过的
        if (subtitle?.renderer == SubtitleRenderer.LIBASS || !fonts.isNullOrEmpty()) {
            rows += fontRows(
                fonts,
                maxFontRows,
            )
        }
        return rows
    }

    private fun subtitleText(subtitle: SubtitleDiagnostics): String = s(
        if (subtitle.renderer == SubtitleRenderer.LIBASS) {
            R.string.player_info_renderer_libass
        } else {
            R.string.player_info_renderer_media3
        },
        subtitle.format,
    )

    private fun levelText(level: Int): String = s(
        when (level) {
            0 -> R.string.player_info_level_0
            1 -> R.string.player_info_level_1
            else -> R.string.player_info_level_2
        },
    )

    private fun fontRows(fonts: List<FontSubstitution>?, maxRows: Int?): List<InfoRow> {
        val label = s(R.string.player_info_fonts)
        if (fonts == null) return listOf(InfoRow(label, s(R.string.player_info_fonts_unknown)))
        if (fonts.isEmpty()) return listOf(InfoRow(label, s(R.string.player_info_fonts_all_found)))
        val lines = fonts.flatMap(::fontLines)
        val shown = if (maxRows != null && lines.size > maxRows) lines.take(maxRows - 1) else lines
        val more = lines.size - shown.size
        return (
            shown + listOfNotNull(
                more.takeIf { it > 0 }?.let { resources.getQuantityString(R.plurals.player_info_fonts_more, it, it) },
            )
            )
            .mapIndexed { index, line -> InfoRow(if (index == 0) label else "", line) }
    }

    private fun fontLines(font: FontSubstitution): List<String> = listOfNotNull(
        font.substitutes.takeIf { it.isNotEmpty() }?.let { substitutes ->
            s(
                if (font.partial) R.string.player_info_font_partial else R.string.player_info_font_substituted,
                font.requested,
                substitutes.joinToString(s(R.string.player_info_list_separator)),
            )
        },
        font.missingGlyphs.takeIf { it > 0 }?.let { s(R.string.player_info_font_missing_glyphs, font.requested, it) },
    )

    private fun displayRows(state: PlayerUiState.Ready, screen: DisplayModeSpec?, hdr: List<String>): List<InfoRow> =
        listOf(
            InfoRow(
                s(R.string.player_info_screen),
                // 电视支持的 HDR 按系统报告的写
                (
                    screen?.let { listOf("${it.width}×${it.height}", "${MediaNumbers.frameRate(it.refreshRate)} Hz") }
                        .orEmpty() +
                        hdr.ifEmpty { listOf(s(R.string.player_info_screen_no_hdr)) }
                    ).dotted(),
            ),
            InfoRow(
                s(R.string.player_info_content_frame_rate),
                state.contentFrameRate?.let { "${MediaNumbers.frameRate(it)} fps" } ?: s(R.string.player_info_unknown),
            ),
            InfoRow(s(R.string.player_info_refresh_rate), frameRateSwitchText(state.frameRateSwitch)),
        )

    private fun modeText(refreshRate: Float, resolution: String?): String =
        listOfNotNull(resolution, "${MediaNumbers.frameRate(refreshRate)} Hz").dotted()

    private fun frameRateSwitchText(switch: FrameRateSwitch): String = when (switch) {
        FrameRateSwitch.Disabled -> s(R.string.player_info_frame_rate_disabled)
        FrameRateSwitch.UnknownFrameRate -> s(R.string.player_info_frame_rate_unknown)
        FrameRateSwitch.Pending -> s(R.string.player_info_frame_rate_pending)
        FrameRateSwitch.AlreadyMatching -> s(R.string.player_info_frame_rate_matching)
        FrameRateSwitch.NoMatchingMode -> s(R.string.player_info_frame_rate_no_mode)
        is FrameRateSwitch.Switched -> s(
            R.string.player_info_frame_rate_switched,
            modeText(switch.refreshRate, switch.resolution),
        )
        is FrameRateSwitch.NotApplied ->
            switch.refreshRate
                ?.let { s(R.string.player_info_frame_rate_not_applied, modeText(it, switch.resolution)) }
                ?: s(R.string.player_info_frame_rate_no_response)
    }

    private fun deviceRows(tier: DeviceTier): List<InfoRow> = listOf(
        InfoRow(s(R.string.player_info_model), "${Build.MANUFACTURER} ${Build.MODEL}"),
        InfoRow(
            s(R.string.player_info_system),
            s(R.string.player_info_system_value, Build.VERSION.RELEASE, Build.VERSION.SDK_INT),
        ),
        InfoRow(
            s(R.string.player_info_tier),
            s(
                when (tier) {
                    DeviceTier.HIGH -> R.string.player_info_tier_high
                    DeviceTier.MID -> R.string.player_info_tier_mid
                    DeviceTier.LOW -> R.string.player_info_tier_low
                },
            ),
        ),
        InfoRow(s(R.string.player_info_app_version), appVersion),
    )

    private fun decoderText(decoder: DecoderInfo): String = s(
        when (decoder.kind) {
            DecoderKind.HARDWARE -> R.string.player_info_decoder_hardware
            DecoderKind.SOFTWARE -> R.string.player_info_decoder_software
            DecoderKind.FFMPEG -> R.string.player_info_decoder_ffmpeg
        },
        decoder.name,
    )

    private fun channelsText(channels: Int): String = PlaybackInfoFormat.channelLayout(channels) ?: when (channels) {
        1 -> s(R.string.player_info_mono)
        2 -> s(R.string.player_info_stereo)
        else -> s(R.string.player_info_channels, channels)
    }
}
