package io.github.gladtbam.koi.feature.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.LocalTextStyle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.pointerTap
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.designsystem.theme.withoutShadowOnDarkContent
import io.github.gladtbam.koi.core.model.DialogueBoost
import io.github.gladtbam.koi.core.model.SoundOutput
import io.github.gladtbam.koi.core.model.SoundOutputKind
import io.github.gladtbam.koi.core.model.StereoSide
import io.github.gladtbam.koi.core.model.SubtitleLook
import io.github.gladtbam.koi.core.model.SubtitleTiming
import io.github.gladtbam.koi.core.ui.ActionListItem
import io.github.gladtbam.koi.core.ui.SwitchListItem
import io.github.gladtbam.koi.core.ui.TrackListItem
import io.github.gladtbam.koi.core.ui.TrackText
import io.github.gladtbam.koi.core.ui.audioTrackText
import io.github.gladtbam.koi.core.ui.dialogueBoostText
import io.github.gladtbam.koi.core.ui.isStyledSubtitle
import io.github.gladtbam.koi.core.ui.joinWithDot
import io.github.gladtbam.koi.core.ui.notSpoken
import io.github.gladtbam.koi.core.ui.positionText
import io.github.gladtbam.koi.core.ui.spokenState
import io.github.gladtbam.koi.core.ui.subtitleTrackText
import io.github.gladtbam.koi.core.ui.tryRequestFocus
import io.github.gladtbam.koi.player.engine.SoundOutputChoice
import java.util.Locale
import kotlin.math.absoluteValue

/**
 * 右侧的字幕面板。选了马上生效，面板不收起，返回键收起。
 * 显示字幕时最上面一行调字幕延迟：左键提前，右键延后，确认键恢复；下一行校正越播越偏的字幕。下面可以再选第二条字幕。
 */
@Composable
internal fun SubtitlePanel(
    state: PlayerUiState.Ready,
    onSelectSubtitle: (Int?) -> Unit,
    onSelectSecondarySubtitle: (Int?) -> Unit,
    onSubtitleDelayChange: ((Long) -> Long) -> Unit,
    onAlignSubtitles: () -> Unit,
    onSubtitleLookChange: ((SubtitleLook) -> SubtitleLook) -> Unit,
    onAddFromPhone: () -> Unit,
    onSearchOnline: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // 打开时焦点放在当前字幕上
    val selectedFocus = remember { FocusRequester() }
    val firstFocus = remember { FocusRequester() }
    FocusOnOpen(selectedFocus, firstFocus)
    val unavailable = stringResource(R.string.player_track_unavailable)
    val look = state.subtitleLook
    // 大小只对 libass 画的 ASS 起作用，第二条是 ASS 时也算
    val styled = state.subtitleOptions.any {
        (it.track.index == state.selectedSubtitle || it.track.index == state.selectedSecondarySubtitle) &&
            isStyledSubtitle(it.track.codec)
    }
    // 当前字幕前面有标题、字幕时间、越播越偏、大小（ASS 才有）、亮度、关闭字幕几行
    val listState =
        rememberPanelListState(
            (if (styled) 6 else 5) + state.subtitleOptions.indexOfFirst { it.track.index == state.selectedSubtitle },
        )

    PanelColumn(
        stringResource(R.string.player_subtitles),
        modifier,
        listState,
        onFocusedRowGone = { if (!selectedFocus.tryRequestFocus()) firstFocus.tryRequestFocus() },
    ) {
        item(key = "subtitles-title") { SectionTitle(stringResource(R.string.player_subtitles)) }
        if (state.selectedSubtitle != null) {
            item(key = "subtitle-delay") {
                AdjustItem(
                    title = stringResource(R.string.player_subtitle_delay),
                    hint = stringResource(
                        when {
                            state.subtitleTiming.driftPpm != 0 -> R.string.player_subtitle_delay_hint_start
                            state.subtitleTiming.delayMillis == 0L -> R.string.player_subtitle_delay_hint
                            else -> R.string.player_subtitle_delay_hint_reset
                        },
                    ),
                    value = stringResource(
                        R.string.player_delay_value,
                        formatSubtitleDelay(state.subtitleTiming.delayMillis),
                    ),
                    onAdjust = { direction, repeats ->
                        onSubtitleDelayChange { it + direction * subtitleDelayStep(repeats) }
                    },
                    onReset = { onSubtitleDelayChange { 0 } },
                )
            }
            item(key = "subtitle-drift") {
                SubtitleDriftItem(state.subtitleTiming, state.subtitleAlignment, onAlignSubtitles)
            }
            if (styled) {
                item(key = "subtitle-size") {
                    AdjustItem(
                        title = stringResource(R.string.player_subtitle_size),
                        hint = stringResource(
                            if (look.assSizePercent == SubtitleLook.DEFAULT_PERCENT) {
                                R.string.player_subtitle_size_hint
                            } else {
                                R.string.player_subtitle_size_hint_reset
                            },
                        ),
                        value = stringResource(R.string.player_percent_value, look.assSizePercent),
                        onAdjust = { direction, _ -> onSubtitleLookChange { it.resized(direction) } },
                        onReset = { onSubtitleLookChange { it.copy(assSizePercent = SubtitleLook.DEFAULT_PERCENT) } },
                    )
                }
            }
            item(key = "subtitle-brightness") {
                AdjustItem(
                    title = stringResource(R.string.player_subtitle_brightness),
                    hint = stringResource(
                        if (look.brightnessPercent == SubtitleLook.DEFAULT_PERCENT) {
                            R.string.player_subtitle_brightness_hint
                        } else {
                            R.string.player_subtitle_brightness_hint_reset
                        },
                    ),
                    value = stringResource(R.string.player_percent_value, look.brightnessPercent),
                    onAdjust = { direction, _ -> onSubtitleLookChange { it.brightened(direction) } },
                    onReset = { onSubtitleLookChange { it.copy(brightnessPercent = SubtitleLook.DEFAULT_PERCENT) } },
                )
            }
        }
        item(key = "subtitle-off") {
            val selected = state.selectedSubtitle == null
            TrackListItem(
                headline = stringResource(R.string.player_subtitles_off),
                supporting = null,
                selected = selected,
                onClick = { onSelectSubtitle(null) },
                modifier = Modifier
                    .focusRequester(firstFocus)
                    .then(if (selected) Modifier.focusRequester(selectedFocus) else Modifier),
            )
        }
        items(state.subtitleOptions, key = { "subtitle/${it.track.index}" }) { option ->
            val selected = state.selectedSubtitle == option.track.index
            OptionItem(
                text = subtitleTrackText(option.track),
                available = option.available,
                unavailableLabel = unavailable,
                selected = selected,
                onClick = { onSelectSubtitle(option.track.index) },
                modifier = if (selected) Modifier.focusRequester(selectedFocus) else Modifier,
            )
        }
        // 第二条字幕：显示着字幕、还有别的字幕可选时才有
        val secondaryOptions = state.subtitleOptions.filter { it.track.index != state.selectedSubtitle }
        if (state.selectedSubtitle != null && secondaryOptions.isNotEmpty()) {
            item(key = "secondary-title") { SectionTitle(stringResource(R.string.player_secondary_subtitles)) }
            item(key = "secondary-off") {
                TrackListItem(
                    headline = stringResource(R.string.player_secondary_subtitles_off),
                    supporting = null,
                    selected = state.selectedSecondarySubtitle == null,
                    onClick = { onSelectSecondarySubtitle(null) },
                )
            }
            items(secondaryOptions, key = { "secondary/${it.track.index}" }) { option ->
                OptionItem(
                    text = subtitleTrackText(option.track),
                    available = option.available,
                    unavailableLabel = unavailable,
                    selected = state.selectedSecondarySubtitle == option.track.index,
                    onClick = { onSelectSecondarySubtitle(option.track.index) },
                )
            }
        }
        item(key = "add-from-phone") {
            TrackListItem(
                headline = stringResource(R.string.player_subtitle_add_from_phone),
                supporting = stringResource(R.string.player_subtitle_add_from_phone_detail),
                selected = false,
                onClick = onAddFromPhone,
                showRadio = false,
            )
        }
        // 只有账号确实能让服务器管理字幕时才有，读不到权限时也不显示
        if (state.remoteSubtitlesAllowed) {
            item(key = "search-online") {
                TrackListItem(
                    headline = stringResource(R.string.player_subtitle_search_online),
                    supporting = stringResource(R.string.player_subtitle_search_online_detail),
                    selected = false,
                    onClick = onSearchOnline,
                    showRadio = false,
                )
            }
        }
    }
}

/** 右侧的音轨面板。选了马上生效，面板不收起，返回键收起。最下面是声道、音量增强（按剧记住），和对所有视频都生效的音画同步、对白增强、统一各片音量、夜间模式。 */
@Composable
internal fun AudioPanel(
    state: PlayerUiState.Ready,
    onSelect: (Int) -> Unit,
    onVolumeLevelingChange: (Boolean) -> Unit,
    onNightModeChange: (Boolean) -> Unit,
    onDialogueBoostChange: (DialogueBoost) -> Unit,
    onStereoSideChange: (StereoSide) -> Unit,
    onStepVolumeBoost: (Int) -> Unit,
    onResetVolumeBoost: () -> Unit,
    onAudioDelayChange: ((Long) -> Long) -> Unit,
    outputs: SoundOutputChoice,
    /** 当前音轨直通给功放，改声音的几项对它都不起作用。 */
    passthrough: Boolean,
    modifier: Modifier = Modifier,
) {
    val selectedFocus = remember { FocusRequester() }
    val firstFocus = remember { FocusRequester() }
    FocusOnOpen(selectedFocus, firstFocus)
    val unavailable = stringResource(R.string.player_track_unavailable)
    val viaServer = stringResource(R.string.player_track_via_server)
    val connected by outputs.connected.collectAsStateWithLifecycle()
    val chosen by outputs.chosen.collectAsStateWithLifecycle()
    // 当前音轨前面有标题一行
    val listState =
        rememberPanelListState(1 + state.audioOptions.indexOfFirst { it.track.index == state.selectedAudio })

    PanelColumn(
        stringResource(R.string.player_audio),
        modifier,
        listState,
        onFocusedRowGone = { if (!selectedFocus.tryRequestFocus()) firstFocus.tryRequestFocus() },
    ) {
        item(key = "audio-title") { SectionTitle(stringResource(R.string.player_audio)) }
        itemsIndexed(state.audioOptions, key = { _, it -> "audio/${it.track.index}" }) { index, option ->
            val selected = state.selectedAudio == option.track.index
            OptionItem(
                text = audioTrackText(option.track),
                available = option.available,
                unavailableLabel = unavailable,
                noteLabel = viaServer.takeIf { option.viaServer },
                selected = selected,
                onClick = { onSelect(option.track.index) },
                modifier = Modifier
                    .then(if (index == 0) Modifier.focusRequester(firstFocus) else Modifier)
                    .then(if (selected) Modifier.focusRequester(selectedFocus) else Modifier),
            )
        }
        // 只接着一个设备时没有可选的
        if (connected.size > 1) {
            item(key = "sound-output") { SoundOutputItem(connected, chosen, outputs::choose) }
        }
        item(key = "audio-delay") {
            AdjustItem(
                title = stringResource(R.string.player_audio_sync),
                hint = if (state.audioDelayMillis == 0L) {
                    stringResource(R.string.player_audio_sync_hint)
                } else {
                    stringResource(R.string.player_audio_sync_hint_reset, soundOutputText(state.soundOutput))
                },
                value = stringResource(R.string.player_delay_value, formatAudioDelay(state.audioDelayMillis)),
                onAdjust = { direction, _ -> onAudioDelayChange { it + direction * AUDIO_DELAY_STEP_MS } },
                onReset = { onAudioDelayChange { 0 } },
            )
        }
        val channels = state.audioOptions.firstOrNull { it.track.index == state.selectedAudio }?.track?.channels ?: 0
        if (channels == 2) {
            item(key = "stereo-side") {
                AdjustItem(
                    title = stringResource(R.string.player_stereo_side),
                    hint = stringResource(
                        when {
                            passthrough -> R.string.player_stereo_side_passthrough
                            state.stereoSide == StereoSide.BOTH -> R.string.player_stereo_side_hint
                            else -> R.string.player_volume_boost_hint_reset
                        },
                    ),
                    value = stereoSideText(state.stereoSide),
                    onAdjust = { direction, _ ->
                        val sides = STEREO_SIDES
                        val next = sides[(sides.indexOf(state.stereoSide) + direction).coerceIn(sides.indices)]
                        if (next != state.stereoSide) onStereoSideChange(next)
                    },
                    onReset = { onStereoSideChange(StereoSide.BOTH) },
                )
            }
        }
        item(key = "volume-boost") {
            AdjustItem(
                title = stringResource(R.string.player_volume_boost),
                hint = stringResource(
                    when {
                        passthrough -> R.string.player_volume_boost_passthrough
                        state.volumeBoostDb == 0 -> R.string.player_volume_boost_hint
                        else -> R.string.player_volume_boost_hint_reset
                    },
                ),
                value = if (state.volumeBoostDb == 0) {
                    stringResource(R.string.player_volume_boost_off)
                } else {
                    stringResource(R.string.player_volume_boost_value, state.volumeBoostDb)
                },
                onAdjust = { direction, _ -> onStepVolumeBoost(direction) },
                onReset = onResetVolumeBoost,
            )
        }
        // 立体声没有单独的对白声道，用不上
        if (channels > 2) {
            item(key = "dialogue-boost") {
                AdjustItem(
                    title = stringResource(R.string.player_dialogue_boost),
                    hint = stringResource(
                        if (passthrough) {
                            R.string.player_dialogue_boost_passthrough
                        } else {
                            R.string.player_dialogue_boost_hint
                        },
                    ),
                    value = dialogueBoostText(state.dialogueBoost),
                    onAdjust = { direction, _ ->
                        val levels = DialogueBoost.entries
                        val next = levels[(state.dialogueBoost.ordinal + direction).coerceIn(levels.indices)]
                        if (next != state.dialogueBoost) onDialogueBoostChange(next)
                    },
                    onReset = { onDialogueBoostChange(DialogueBoost.OFF) },
                )
            }
        }
        item(key = "volume-leveling") {
            AudioSwitchItem(
                checked = state.volumeLeveling,
                title = stringResource(R.string.player_volume_leveling),
                hint = stringResource(
                    if (passthrough) {
                        R.string.player_volume_leveling_passthrough
                    } else {
                        R.string.player_volume_leveling_hint
                    },
                ),
                onChange = onVolumeLevelingChange,
            )
        }
        item(key = "night-mode") {
            AudioSwitchItem(
                checked = state.nightMode,
                title = stringResource(R.string.player_night_mode),
                hint = stringResource(
                    when {
                        passthrough -> R.string.player_night_mode_passthrough
                        state.nightAdjusted -> R.string.player_night_hint
                        else -> R.string.player_night_mode_hint
                    },
                ),
                onChange = onNightModeChange,
            )
        }
    }
}

/** 声音从哪个设备出来，左右键在“自动”和接着的几个设备之间换。[chosen] 没接着时等于自动。 */
@Composable
private fun SoundOutputItem(connected: List<SoundOutput>, chosen: SoundOutput?, onChoose: (SoundOutput?) -> Unit) {
    val choices = listOf(null) + connected
    val index = choices.indexOf(chosen).coerceAtLeast(0)
    AdjustItem(
        title = stringResource(R.string.player_output),
        hint = stringResource(if (index == 0) R.string.player_output_hint else R.string.player_output_hint_reset),
        value = choices[index]?.let { outputName(it) } ?: stringResource(R.string.player_output_auto),
        onAdjust = { direction, repeats ->
            val next = (index + direction).coerceIn(choices.indices)
            // 按住不放时不连着换，每换一次声音都会停顿一下
            if (next != index && repeats == 0) onChoose(choices[next])
        },
        onReset = { onChoose(null) },
    )
}

/** 从左到右的顺序：按左键听左声道，按右键听右声道。 */
private val STEREO_SIDES = listOf(StereoSide.LEFT, StereoSide.BOTH, StereoSide.RIGHT)

@Composable
private fun stereoSideText(side: StereoSide): String = stringResource(
    when (side) {
        StereoSide.BOTH -> R.string.player_stereo_side_both
        StereoSide.LEFT -> R.string.player_stereo_side_left
        StereoSide.RIGHT -> R.string.player_stereo_side_right
    },
)

/** 改声音的开关，按确认键切换，改了马上生效，也记进设置。 */
@Composable
private fun AudioSwitchItem(checked: Boolean, title: String, hint: String, onChange: (Boolean) -> Unit) {
    SwitchListItem(
        checked = checked,
        onClick = { onChange(!checked) },
        headlineContent = { Text(title, style = LocalTextStyle.current.withoutShadowOnDarkContent()) },
        supportingContent = { Text(hint, style = LocalTextStyle.current.withoutShadowOnDarkContent()) },
    )
}

/** 一打开就滚到选中的第 [selectedItem] 行上面几行：选项多时它可能在屏幕外，没排版出来就拿不到焦点。 */
@Composable
private fun rememberPanelListState(selectedItem: Int): LazyListState =
    rememberLazyListState(initialFirstVisibleItemIndex = (selectedItem - 3).coerceAtLeast(0))

/** 打开面板时焦点放在当前选中的一项；没有选中的时放在第一项。 */
@Composable
internal fun FocusOnOpen(selectedFocus: FocusRequester, firstFocus: FocusRequester? = null) {
    LaunchedEffect(Unit) {
        withFrameNanos { }
        if (!selectedFocus.tryRequestFocus()) firstFocus?.tryRequestFocus()
    }
}

@Composable
private fun OptionItem(
    text: TrackText,
    available: Boolean,
    unavailableLabel: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** 能选，但有额外说明，比如要请服务器转码。 */
    noteLabel: String? = null,
) {
    TrackListItem(
        headline = text.headline,
        supporting = joinWithDot(listOfNotNull(text.supporting, if (available) noteLabel else unavailableLabel))
            .ifEmpty { null },
        selected = selected,
        onClick = onClick,
        enabled = available,
        modifier = modifier,
    )
}

/** 校正越播越偏的字幕：在前后两处各调准一次，每次调准后按这一行；校正过以后按它取消。 */
@Composable
private fun SubtitleDriftItem(timing: SubtitleTiming, alignment: SubtitleAlignment, onClick: () -> Unit) {
    val corrected = timing.driftPpm != 0
    AdjustItem(
        title = stringResource(R.string.player_subtitle_drift),
        hint = stringResource(
            when {
                corrected -> R.string.player_subtitle_drift_on
                alignment is SubtitleAlignment.First -> R.string.player_subtitle_drift_second
                alignment == SubtitleAlignment.Same -> R.string.player_subtitle_drift_same
                alignment == SubtitleAlignment.TooDifferent -> R.string.player_subtitle_drift_too_different
                else -> R.string.player_subtitle_drift_first
            },
        ),
        value = when {
            corrected -> stringResource(R.string.player_drift_value, formatSubtitleDelay(timing.driftMillisPerHour))
            alignment is SubtitleAlignment.First -> positionText(alignment.positionMillis)
            else -> ""
        },
        onAdjust = null,
        onReset = onClick,
    )
}

/**
 * 用左右键调的一行，[value] 显示在右边，确认键恢复默认。[onAdjust] 的第二个参数是按住不放时系统重复了几次；
 * 为 null 时左右键没有用。用鼠标或手指点值的左边、右边也一样。
 */
@Composable
internal fun AdjustItem(
    title: String,
    hint: String,
    value: String,
    onAdjust: ((direction: Int, repeats: Int) -> Unit)?,
    onReset: () -> Unit,
) {
    ActionListItem(
        onClick = onReset,
        headlineContent = { Text(title, style = LocalTextStyle.current.withoutShadowOnDarkContent()) },
        supportingContent = { Text(hint, style = LocalTextStyle.current.withoutShadowOnDarkContent()) },
        trailingContent = {
            val style = MaterialTheme.typography.titleMedium.withoutShadowOnDarkContent()
            Box {
                // 箭头和值读屏都不念：读屏的人用左右键，值在上面的状态里
                Text(
                    text = if (onAdjust == null) value else "‹ $value ›",
                    // 蓝牙设备的名字可能很长，不能把左边的标题挤没了
                    modifier = Modifier.widthIn(max = ValueMaxWidth).notSpoken(),
                    style = style,
                    maxLines = 1,
                    overflow = TextOverflow.MiddleEllipsis,
                )
                if (onAdjust != null) {
                    // 点左半边减、右半边加，比只点箭头容易点中
                    Row(modifier = Modifier.matchParentSize()) {
                        Box(modifier = Modifier.weight(1f).fillMaxHeight().pointerTap { onAdjust(-1, 0) })
                        Box(modifier = Modifier.weight(1f).fillMaxHeight().pointerTap { onAdjust(1, 0) })
                    }
                }
            }
        },
        modifier = Modifier.spokenState(value).onPreviewKeyEvent { event ->
            val direction = when (event.key) {
                Key.DirectionLeft -> -1
                Key.DirectionRight -> 1
                else -> return@onPreviewKeyEvent false
            }
            if (event.type == KeyEventType.KeyDown) onAdjust?.invoke(direction, event.nativeKeyEvent.repeatCount)
            // 左右键都留在这一行，不让焦点移走
            true
        },
    )
}

@Composable
internal fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        color = KoiTheme.colors.playerTextSecondary,
        modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 8.dp),
    )
}

/** 按住方向键时系统重复发按键，重复几次以后步子加大。 */
internal fun subtitleDelayStep(repeatCount: Int): Long =
    if (repeatCount < SUBTITLE_DELAY_FAST_AFTER_REPEATS) SUBTITLE_DELAY_STEP_MS else SUBTITLE_DELAY_FAST_STEP_MS

/** 字幕延迟换算成秒，保留一位小数，带正负号：0.0、+0.3、-1.5。 */
internal fun formatSubtitleDelay(delayMillis: Long): String = formatDelay(delayMillis, "%.1f")

/** 选输出设备时写的名字，和 [soundOutputText] 不同的是单独成词，不是句子里的一部分。 */
@Composable
private fun outputName(output: SoundOutput): String = output.name ?: stringResource(
    when (output.kind) {
        SoundOutputKind.SPEAKER -> R.string.player_output_speaker
        SoundOutputKind.HDMI -> R.string.player_output_hdmi
        SoundOutputKind.ARC -> R.string.player_output_arc
        SoundOutputKind.BLUETOOTH -> R.string.player_output_bluetooth
        SoundOutputKind.USB -> R.string.player_output_usb
        SoundOutputKind.WIRED -> R.string.player_output_wired
        SoundOutputKind.DIGITAL -> R.string.player_output_digital
        SoundOutputKind.OTHER -> R.string.player_output_auto
    },
)

/** 声音正在用的设备：蓝牙和 USB 设备写它自己的名字。 */
@Composable
internal fun soundOutputText(output: SoundOutput): String = output.name ?: stringResource(
    when (output.kind) {
        SoundOutputKind.SPEAKER -> R.string.player_sound_output_speaker
        SoundOutputKind.HDMI -> R.string.player_sound_output_hdmi
        SoundOutputKind.ARC -> R.string.player_sound_output_arc
        SoundOutputKind.BLUETOOTH -> R.string.player_sound_output_bluetooth
        SoundOutputKind.USB -> R.string.player_sound_output_usb
        SoundOutputKind.WIRED -> R.string.player_sound_output_wired
        SoundOutputKind.DIGITAL -> R.string.player_sound_output_digital
        SoundOutputKind.OTHER -> R.string.player_sound_output_other
    },
)

/** 音画同步换算成秒，每次调 0.05 秒，保留两位小数：0.00、+0.05、-0.20。 */
internal fun formatAudioDelay(delayMillis: Long): String = formatDelay(delayMillis, "%.2f")

private fun formatDelay(delayMillis: Long, format: String): String {
    val seconds = String.format(Locale.ROOT, format, delayMillis.absoluteValue / 1000.0)
    val sign = when {
        delayMillis > 0 -> "+"
        delayMillis < 0 -> "-"
        else -> ""
    }
    return "$sign$seconds"
}

private const val AUDIO_DELAY_STEP_MS = 50L
private const val SUBTITLE_DELAY_STEP_MS = 100L
private const val SUBTITLE_DELAY_FAST_STEP_MS = 500L
private const val SUBTITLE_DELAY_FAST_AFTER_REPEATS = 10

private val ValueMaxWidth = 200.dp
