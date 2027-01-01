package io.github.gladtbam.koi.feature.settings.server

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.gladtbam.koi.core.model.PhoneField
import io.github.gladtbam.koi.feature.settings.R
import io.github.gladtbam.koi.feature.settings.SavedTextLabels
import io.github.gladtbam.koi.feature.settings.SavedTextPage
import io.github.gladtbam.koi.feature.settings.SavedTextResult

/** 设置里的“唤醒服务器”：填一次服务器的 MAC 地址，以后打开 Koi 时自动唤醒它。 */
@Composable
fun ServerWakeScreen(modifier: Modifier = Modifier, viewModel: ServerWakeViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    SavedTextPage(
        labels = SavedTextLabels(
            title = stringResource(R.string.server_wake_title),
            intro = stringResource(R.string.server_wake_intro, state.serverName),
            label = stringResource(R.string.server_wake_label),
            placeholder = stringResource(R.string.server_wake_placeholder),
            save = stringResource(R.string.server_wake_save),
            remove = stringResource(R.string.server_wake_remove),
        ),
        saved = state.macAddress,
        result = state.result?.let {
            SavedTextResult(stringResource(it.text()), failed = it == ServerWakeResult.INVALID, state.attempt)
        },
        onSave = viewModel::save,
        onRemove = viewModel::remove,
        phoneField = PhoneField.MAC_ADDRESS,
        modifier = modifier,
        keyboardType = KeyboardType.Ascii,
        ready = state.serverName.isNotEmpty(),
    )
}

@StringRes
private fun ServerWakeResult.text(): Int = when (this) {
    ServerWakeResult.SAVED -> R.string.server_wake_saved
    ServerWakeResult.REMOVED -> R.string.server_wake_removed
    ServerWakeResult.INVALID -> R.string.server_wake_invalid
}
