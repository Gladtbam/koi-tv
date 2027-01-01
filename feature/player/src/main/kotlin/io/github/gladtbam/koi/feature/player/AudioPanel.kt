package io.github.gladtbam.koi.feature.player

import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.key
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.LocalTextStyle
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.theme.withoutShadowOnDarkContent
import io.github.gladtbam.koi.core.model.DialogueBoost
import io.github.gladtbam.koi.core.model.SoundOutput
import io.github.gladtbam.koi.core.model.SoundOutputKind
import io.github.gladtbam.koi.core.model.StereoSide
import io.github.gladtbam.koi.core.ui.SwitchListItem
import io.github.gladtbam.koi.core.ui.audioTrackText
import io.github.gladtbam.koi.core.ui.dialogueBoostText
import io.github.gladtbam.koi.core.ui.tryRequestFocus
import io.github.gladtbam.koi.player.engine.SoundOutputChoice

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
        item(key = "audio-delay") { AudioDelayItem(state.audioDelayMillis, state.soundOutput, onAudioDelayChange) }
        val channels = state.audioOptions.firstOrNull { it.track.index == state.selectedAudio }?.track?.channels ?: 0
        if (channels == 2) {
            item(key = "stereo-side") { StereoSideItem(state.stereoSide, passthrough, onStereoSideChange) }
        }
        item(key = "volume-boost") {
            VolumeBoostItem(state.volumeBoostDb, passthrough, onStepVolumeBoost, onResetVolumeBoost)
        }
        // 立体声没有单独的对白声道，用不上
        if (channels > 2) {
            item(key = "dialogue-boost") { DialogueBoostItem(state.dialogueBoost, passthrough, onDialogueBoostChange) }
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

/** 声音提前或延后，[output] 是正在用的设备：按设备分别记住。 */
@Composable
private fun AudioDelayItem(delayMillis: Long, output: SoundOutput, onChange: ((Long) -> Long) -> Unit) = AdjustItem(
    title = stringResource(R.string.player_audio_sync),
    hint = if (delayMillis == 0L) {
        stringResource(R.string.player_audio_sync_hint)
    } else {
        stringResource(R.string.player_audio_sync_hint_reset, soundOutputText(output))
    },
    value = stringResource(R.string.player_delay_value, formatAudioDelay(delayMillis)),
    onAdjust = { direction, _ -> onChange { it + direction * AUDIO_DELAY_STEP_MS } },
    onReset = { onChange { 0 } },
)

@Composable
private fun StereoSideItem(side: StereoSide, passthrough: Boolean, onChange: (StereoSide) -> Unit) = AdjustItem(
    title = stringResource(R.string.player_stereo_side),
    hint = stringResource(
        when {
            passthrough -> R.string.player_stereo_side_passthrough
            side == StereoSide.BOTH -> R.string.player_stereo_side_hint
            else -> R.string.player_volume_boost_hint_reset
        },
    ),
    value = stereoSideText(side),
    onAdjust = { direction, _ ->
        val sides = STEREO_SIDES
        val next = sides[(sides.indexOf(side) + direction).coerceIn(sides.indices)]
        if (next != side) onChange(next)
    },
    onReset = { onChange(StereoSide.BOTH) },
)

@Composable
private fun VolumeBoostItem(boostDb: Int, passthrough: Boolean, onStep: (Int) -> Unit, onReset: () -> Unit) =
    AdjustItem(
        title = stringResource(R.string.player_volume_boost),
        hint = stringResource(
            when {
                passthrough -> R.string.player_volume_boost_passthrough
                boostDb == 0 -> R.string.player_volume_boost_hint
                else -> R.string.player_volume_boost_hint_reset
            },
        ),
        value = if (boostDb == 0) {
            stringResource(R.string.player_volume_boost_off)
        } else {
            stringResource(R.string.player_volume_boost_value, boostDb)
        },
        onAdjust = { direction, _ -> onStep(direction) },
        onReset = onReset,
    )

@Composable
private fun DialogueBoostItem(boost: DialogueBoost, passthrough: Boolean, onChange: (DialogueBoost) -> Unit) =
    AdjustItem(
        title = stringResource(R.string.player_dialogue_boost),
        hint = stringResource(
            if (passthrough) {
                R.string.player_dialogue_boost_passthrough
            } else {
                R.string.player_dialogue_boost_hint
            },
        ),
        value = dialogueBoostText(boost),
        onAdjust = { direction, _ ->
            val levels = DialogueBoost.entries
            val next = levels[(boost.ordinal + direction).coerceIn(levels.indices)]
            if (next != boost) onChange(next)
        },
        onReset = { onChange(DialogueBoost.OFF) },
    )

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

private const val AUDIO_DELAY_STEP_MS = 50L
