package io.github.gladtbam.koi.feature.settings.category

import androidx.compose.foundation.focusable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.gladtbam.koi.core.data.RemoteKeyBindings
import io.github.gladtbam.koi.core.designsystem.KoiDialog
import io.github.gladtbam.koi.core.designsystem.pointerTap
import io.github.gladtbam.koi.core.model.RemoteKeyHelp
import io.github.gladtbam.koi.core.model.SeekSeconds
import io.github.gladtbam.koi.core.ui.FocusMemory
import io.github.gladtbam.koi.core.ui.LocalInterfaceEffects
import io.github.gladtbam.koi.core.ui.RemoteKeyHelpCard
import io.github.gladtbam.koi.core.ui.announced
import io.github.gladtbam.koi.core.ui.remoteKeyHelpSpeech
import io.github.gladtbam.koi.core.ui.tryRequestFocus
import io.github.gladtbam.koi.feature.settings.R
import io.github.gladtbam.koi.feature.settings.SettingsDestination
import io.github.gladtbam.koi.feature.settings.SettingsViewModel

/** “遥控器”：按键对应的操作，快进快退一次走几秒。 */
@Composable
internal fun RemoteSettingsPage(
    viewModel: SettingsViewModel,
    focusMemory: FocusMemory,
    onOpen: (SettingsDestination) -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val seekSeconds = uiState.playback.seekSeconds
    var helpOpen by remember { mutableStateOf(false) }
    SettingsPage(stringResource(R.string.settings_remote), focusMemory, modifier) {
        item {
            LinkSettingRow(
                title = stringResource(R.string.settings_remote_keys),
                detail = stringResource(R.string.settings_remote_keys_detail),
                onClick = { onOpen(SettingsDestination.REMOTE_KEYS) },
                modifier = Modifier.settingRow(focusMemory, "remoteKeys", isDefault = true),
            )
        }
        item {
            LinkSettingRow(
                title = stringResource(R.string.settings_key_help),
                detail = stringResource(R.string.settings_key_help_detail),
                onClick = { helpOpen = true },
                modifier = Modifier.settingRow(focusMemory, "keyHelp"),
            )
        }
        item {
            SecondsSettingRow(
                title = stringResource(R.string.settings_seek_back),
                seconds = seekSeconds.back,
                onSelect = { seconds ->
                    viewModel.updatePlayback { it.copy(seekSeconds = it.seekSeconds.copy(back = seconds)) }
                },
                description = stringResource(R.string.settings_seek_back_description),
                modifier = Modifier.settingRow(focusMemory, "seekBack"),
            )
        }
        item {
            SecondsSettingRow(
                title = stringResource(R.string.settings_seek_forward),
                seconds = seekSeconds.forward,
                onSelect = { seconds ->
                    viewModel.updatePlayback { it.copy(seekSeconds = it.seekSeconds.copy(forward = seconds)) }
                },
                description = stringResource(R.string.settings_seek_forward_description),
                modifier = Modifier.settingRow(focusMemory, "seekForward"),
            )
        }
        item {
            SecondsSettingRow(
                title = stringResource(R.string.settings_seek_step),
                seconds = seekSeconds.step,
                onSelect = { seconds ->
                    viewModel.updatePlayback { it.copy(seekSeconds = it.seekSeconds.copy(step = seconds)) }
                },
                description = stringResource(R.string.settings_seek_step_description),
                modifier = Modifier.settingRow(focusMemory, "seekStep"),
            )
        }
        item {
            SwitchSettingRow(
                title = stringResource(R.string.settings_faster_seeking),
                detail = stringResource(R.string.settings_faster_seeking_detail),
                checked = uiState.playback.fasterSeeking,
                onChange = { enabled -> viewModel.updatePlayback { it.copy(fasterSeeking = enabled) } },
                modifier = Modifier.settingRow(focusMemory, "fasterSeeking"),
            )
        }
    }
    if (helpOpen) {
        // 简洁界面里有的操作不起作用，说明里也不列
        val bindings = uiState.keyBindings.let { if (LocalInterfaceEffects.current.simple) it.simple() else it }
        KeyHelpDialog(RemoteKeyBindings.help(bindings), seekSeconds, onDismiss = { helpOpen = false })
    }
}

/** 按键说明，按任意键关掉。松开时才关：不然松开的那一下会落到后面的页面上。 */
@Composable
private fun KeyHelpDialog(rows: List<RemoteKeyHelp>, seekSeconds: SeekSeconds, onDismiss: () -> Unit) {
    val hint = stringResource(R.string.settings_key_help_hint)
    var pressed by remember { mutableStateOf(false) }
    KoiDialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            withFrameNanos { }
            focus.tryRequestFocus()
        }
        RemoteKeyHelpCard(
            rows = rows,
            seekSeconds = seekSeconds,
            hint = hint,
            modifier = Modifier
                .announced(remoteKeyHelpSpeech(rows, seekSeconds, hint))
                .focusRequester(focus)
                .pointerTap(onDismiss)
                .onPreviewKeyEvent { event ->
                    // 音量键之类归系统，返回键由对话框处理
                    if (RemoteKeyBindings.isReserved(event.nativeKeyEvent.keyCode)) return@onPreviewKeyEvent false
                    when (event.type) {
                        KeyEventType.KeyDown -> pressed = true
                        KeyEventType.KeyUp -> if (pressed) onDismiss()
                    }
                    true
                }
                .focusable(),
        )
    }
}
