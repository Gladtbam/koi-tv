package io.github.gladtbam.koi.feature.settings.server

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.component.KoiTextField
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.ui.RestoreFocusEffect
import io.github.gladtbam.koi.core.ui.focusLine
import io.github.gladtbam.koi.core.ui.rememberFocusMemory
import io.github.gladtbam.koi.core.ui.restorableFocus
import io.github.gladtbam.koi.core.ui.spokenNow
import io.github.gladtbam.koi.core.ui.tryRequestFocus
import io.github.gladtbam.koi.feature.settings.R
import io.github.gladtbam.koi.feature.settings.SettingsListPage

/** 设置里的“唤醒服务器”：填一次服务器的 MAC 地址，以后打开 Koi 时自动唤醒它。 */
@Composable
fun ServerWakeScreen(modifier: Modifier = Modifier, viewModel: ServerWakeViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    ServerWakeContent(state, viewModel::save, viewModel::remove, modifier)
}

@Composable
internal fun ServerWakeContent(
    state: ServerWakeUiState,
    onSave: (String) -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val focusMemory = rememberFocusMemory()
    RestoreFocusEffect(focusMemory, state.serverName.isNotEmpty())
    val saveButton = remember { FocusRequester() }
    val input = rememberTextFieldState()
    // 保存后换成统一的写法，清除后清空
    LaunchedEffect(state.macAddress) {
        state.macAddress?.let { input.setTextAndPlaceCursorAtEnd(it) } ?: input.clearText()
    }

    SettingsListPage(
        title = stringResource(R.string.server_wake_title),
        intro = stringResource(R.string.server_wake_intro, state.serverName),
        focusMemory = focusMemory,
        modifier = modifier,
    ) {
        item(key = "input") {
            KoiTextField(
                state = input,
                label = stringResource(R.string.server_wake_label),
                placeholder = stringResource(R.string.server_wake_placeholder),
                keyboardType = KeyboardType.Ascii,
                imeAction = ImeAction.Done,
                onImeAction = { onSave(input.text.toString()) },
                modifier = Modifier
                    .padding(top = 8.dp)
                    .restorableFocus(focusMemory, key = "input", isDefault = true),
            )
        }
        item(key = "actions") {
            Row(Modifier.focusLine(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = { onSave(input.text.toString()) }, modifier = Modifier.focusRequester(saveButton)) {
                    Text(stringResource(R.string.server_wake_save))
                }
                if (state.macAddress != null) {
                    // 清除后这个按钮会消失，先把焦点交给“保存”
                    OutlinedButton(
                        onClick = {
                            saveButton.tryRequestFocus()
                            onRemove()
                        },
                    ) { Text(stringResource(R.string.server_wake_remove)) }
                }
            }
        }
        state.result?.let { result ->
            item(key = "result/${state.attempt}") {
                val text = stringResource(result.text())
                Text(
                    text = text,
                    modifier = Modifier.spokenNow(text),
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (result == ServerWakeResult.INVALID) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }
    }
}

@StringRes
private fun ServerWakeResult.text(): Int = when (this) {
    ServerWakeResult.SAVED -> R.string.server_wake_saved
    ServerWakeResult.REMOVED -> R.string.server_wake_removed
    ServerWakeResult.INVALID -> R.string.server_wake_invalid
}

@Preview(device = "id:tv_1080p")
@Composable
private fun ServerWakePreview() {
    KoiTheme {
        ServerWakeContent(
            state = ServerWakeUiState("家里的 NAS", "00:11:32:AA:BB:CC", ServerWakeResult.SAVED),
            onSave = {},
            onRemove = {},
        )
    }
}
