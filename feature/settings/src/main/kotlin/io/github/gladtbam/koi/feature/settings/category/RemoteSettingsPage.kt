package io.github.gladtbam.koi.feature.settings.category

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.gladtbam.koi.core.ui.rememberFocusMemory
import io.github.gladtbam.koi.feature.settings.R
import io.github.gladtbam.koi.feature.settings.SettingsDestination
import io.github.gladtbam.koi.feature.settings.SettingsViewModel

/** “遥控器”：按键对应的操作，快进快退一次走几秒。 */
@Composable
internal fun RemoteSettingsPage(viewModel: SettingsViewModel, onOpen: (SettingsDestination) -> Unit, modifier: Modifier = Modifier) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val seekSeconds = uiState.seekSeconds
    val focusMemory = rememberFocusMemory()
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
            SecondsSettingRow(
                title = stringResource(R.string.settings_seek_back),
                seconds = seekSeconds.back,
                onSelect = { seconds -> viewModel.updateSeekSeconds { it.copy(back = seconds) } },
                description = stringResource(R.string.settings_seek_back_description),
                modifier = Modifier.settingRow(focusMemory, "seekBack"),
            )
        }
        item {
            SecondsSettingRow(
                title = stringResource(R.string.settings_seek_forward),
                seconds = seekSeconds.forward,
                onSelect = { seconds -> viewModel.updateSeekSeconds { it.copy(forward = seconds) } },
                description = stringResource(R.string.settings_seek_forward_description),
                modifier = Modifier.settingRow(focusMemory, "seekForward"),
            )
        }
        item {
            SecondsSettingRow(
                title = stringResource(R.string.settings_seek_step),
                seconds = seekSeconds.step,
                onSelect = { seconds -> viewModel.updateSeekSeconds { it.copy(step = seconds) } },
                description = stringResource(R.string.settings_seek_step_description),
                modifier = Modifier.settingRow(focusMemory, "seekStep"),
            )
        }
    }
}
