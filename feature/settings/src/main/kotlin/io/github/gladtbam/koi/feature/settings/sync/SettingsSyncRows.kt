package io.github.gladtbam.koi.feature.settings.sync

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.data.sync.SettingsSide
import io.github.gladtbam.koi.core.data.sync.SyncStatus
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.ui.PromptDialog
import io.github.gladtbam.koi.core.ui.rememberTvConfirmation
import io.github.gladtbam.koi.core.ui.spokenList
import io.github.gladtbam.koi.core.ui.spokenNow
import io.github.gladtbam.koi.feature.settings.R
import io.github.gladtbam.koi.feature.settings.category.LinkSettingRow
import io.github.gladtbam.koi.feature.settings.category.SwitchSettingRow

/** “同步设置”的开关。说明的位置也用来写正在做什么、没开成的原因。 */
@Composable
internal fun SettingsSyncRow(
    uiState: SettingsSyncUiState,
    serverName: String,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val progress = when (uiState.step) {
        SyncStep.TURNING_ON -> stringResource(R.string.settings_sync_turning_on)
        SyncStep.NOT_TURNED_ON ->
            stringResource(
                if (uiState.unreachable) R.string.settings_sync_unreachable else R.string.settings_sync_refused,
            )
        else -> null
    }
    SwitchSettingRow(
        title = stringResource(R.string.settings_sync),
        checked = uiState.status != SyncStatus.OFF,
        onChange = onChange,
        modifier = modifier.spokenNow(progress),
        detail = progress ?: when (uiState.status) {
            SyncStatus.FAILING -> stringResource(R.string.settings_sync_failing)
            else -> stringResource(R.string.settings_sync_detail, serverName)
        },
    )
}

/** 按一次先问，再按一次才清除；移开焦点就取消。 */
@Composable
internal fun ClearSyncedSettingsRow(uiState: SettingsSyncUiState, onClear: () -> Unit, modifier: Modifier = Modifier) {
    val confirmation = rememberTvConfirmation()
    val progress = when {
        confirmation.isAsking -> stringResource(R.string.storage_confirm)
        uiState.step == SyncStep.CLEARING -> stringResource(R.string.storage_clearing)
        uiState.step == SyncStep.CLEARED -> stringResource(R.string.settings_sync_cleared)
        uiState.step == SyncStep.NOT_CLEARED ->
            stringResource(
                if (uiState.unreachable) {
                    R.string.settings_sync_clear_unreachable
                } else {
                    R.string.settings_sync_clear_refused
                },
            )
        else -> null
    }
    LinkSettingRow(
        title = stringResource(R.string.settings_sync_clear),
        detail = progress ?: stringResource(R.string.settings_sync_clear_detail),
        onClick = {
            // 刚清除完，没有可清除的了
            val cleared = uiState.step == SyncStep.CLEARED && uiState.status == SyncStatus.OFF
            if (!uiState.step.isBusy && !cleared) confirmation.press(onClear)
        },
        modifier = modifier
            .onFocusChanged { if (!it.hasFocus) confirmation.cancel() }
            .spokenNow(progress),
    )
}

/** 服务器上已经有一份时问留哪一份。按返回键就不开同步。 */
@Composable
internal fun ChooseSettingsDialog(onChoose: (SettingsSide) -> Unit, onDismiss: () -> Unit) {
    val title = stringResource(R.string.settings_sync_choose_title)
    val body = stringResource(R.string.settings_sync_choose_body)
    PromptDialog(spoken = spokenList(title, body), onDismiss = onDismiss, maxWidth = 760.dp) { initialFocus ->
        Text(text = title, style = MaterialTheme.typography.titleLarge)
        Text(
            text = body,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = { onChoose(SettingsSide.SERVER) }, modifier = Modifier.focusRequester(initialFocus)) {
                Text(stringResource(R.string.settings_sync_use_server))
            }
            OutlinedButton(onClick = { onChoose(SettingsSide.THIS_TV) }) {
                Text(stringResource(R.string.settings_sync_use_tv))
            }
        }
    }
}

@Preview(device = "id:tv_1080p")
@Composable
private fun ChooseSettingsDialogPreview() {
    KoiTheme { ChooseSettingsDialog(onChoose = {}, onDismiss = {}) }
}
