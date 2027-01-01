package io.github.gladtbam.koi.feature.settings.category

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.gladtbam.koi.core.data.update.AvailableUpdate
import io.github.gladtbam.koi.core.ui.FocusMemory
import io.github.gladtbam.koi.core.ui.rememberAppVersionText
import io.github.gladtbam.koi.feature.settings.R
import io.github.gladtbam.koi.feature.settings.SettingsDestination
import io.github.gladtbam.koi.feature.settings.SettingsViewModel
import io.github.gladtbam.koi.feature.settings.reset.ResetSettingsRow
import io.github.gladtbam.koi.feature.settings.update.MirrorViewModel
import io.github.gladtbam.koi.feature.settings.update.SettingsUpdateDialog
import io.github.gladtbam.koi.feature.settings.update.UpdateActions
import io.github.gladtbam.koi.feature.settings.update.UpdateCheckRequest
import io.github.gladtbam.koi.feature.settings.update.updateItems

/** “关于”：版本和更新、设备能力、存储占用、导出和导入设置、法律文件。 */
@Composable
internal fun AboutSettingsPage(
    viewModel: SettingsViewModel,
    focusMemory: FocusMemory,
    onOpen: (SettingsDestination) -> Unit,
    modifier: Modifier = Modifier,
    mirrorViewModel: MirrorViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val mirror by mirrorViewModel.address.collectAsStateWithLifecycle()
    val update by viewModel.updateState.collectAsStateWithLifecycle()
    val updateActions = remember(viewModel) {
        UpdateActions(
            onCheck = viewModel::checkForUpdates,
            onAutoCheckChange = viewModel::setAutoCheckUpdates,
            onTestChannelChange = viewModel::setTestUpdates,
            onUpdate = viewModel::startUpdate,
            onCancel = viewModel::cancelUpdate,
            onReinstall = viewModel::reinstallUpdate,
            onSkip = viewModel::skipUpdate,
        )
    }
    var updateDialog by remember { mutableStateOf<AvailableUpdate?>(null) }
    var updateCheck by remember { mutableStateOf(UpdateCheckRequest.NONE) }
    val version = stringResource(R.string.settings_app_version) to rememberAppVersionText()
    val server = uiState.activeAccount?.let {
        stringResource(R.string.settings_server) to
            stringResource(R.string.settings_server_detail, it.serverName, it.serverType.productName, it.serverVersion)
    }
    SettingsPage(
        title = stringResource(R.string.settings_about),
        focusMemory = focusMemory,
        modifier = modifier,
        info = spokenInfo(version, server),
    ) {
        item {
            // 排成一行，打开时第一项不用往下滚，标题也看得到
            Row(horizontalArrangement = Arrangement.spacedBy(48.dp)) {
                listOfNotNull(version, server).forEach { (label, value) -> InfoItem(label, value) }
            }
        }
        updateItems(
            state = update,
            actions = updateActions,
            focusMemory = focusMemory,
            onCheck = {
                updateCheck = UpdateCheckRequest.REQUESTED
                updateActions.onCheck()
            },
            onOpenUpdate = { updateDialog = it },
        )
        item {
            LinkSettingRow(
                title = stringResource(R.string.settings_mirror),
                detail = mirror?.let { stringResource(R.string.settings_mirror_on, it.substringAfter("://")) }
                    ?: stringResource(R.string.settings_mirror_off),
                onClick = { onOpen(SettingsDestination.DOWNLOAD_MIRROR) },
                modifier = Modifier.settingRow(focusMemory, SettingsDestination.DOWNLOAD_MIRROR.name),
            )
        }
        if (uiState.errorReportsAvailable) {
            item {
                SwitchSettingRow(
                    title = stringResource(R.string.settings_error_reports),
                    detail = stringResource(R.string.settings_error_reports_detail),
                    checked = uiState.errorReportsEnabled,
                    onChange = viewModel::setErrorReports,
                    modifier = Modifier.settingRow(focusMemory, "errorReports"),
                )
            }
        }
        item { ResetSettingsRow(Modifier.settingRow(focusMemory, "resetSettings")) }
        item { GuideRow(Modifier.settingRow(focusMemory, "guide")) }
        items(ABOUT_LINKS, key = { it.destination }) { link ->
            LinkSettingRow(
                title = stringResource(link.title),
                detail = stringResource(link.detail),
                onClick = { onOpen(link.destination) },
                modifier = Modifier.settingRow(focusMemory, link.destination.name),
            )
        }
    }
    SettingsUpdateDialog(
        state = update,
        actions = updateActions,
        update = updateDialog,
        request = updateCheck,
        onRequestChange = { updateCheck = it },
        onClose = { updateDialog = null },
        onOpen = { updateDialog = it },
    )
}

internal class AboutLink(val destination: SettingsDestination, val title: Int, val detail: Int)

internal val ABOUT_LINKS = listOf(
    AboutLink(SettingsDestination.DEVICE, R.string.settings_device, R.string.settings_device_detail),
    AboutLink(SettingsDestination.SCREENSHOTS, R.string.storage_screenshots, R.string.screenshots_detail),
    AboutLink(SettingsDestination.STORAGE, R.string.settings_storage, R.string.settings_storage_detail),
    AboutLink(SettingsDestination.TRANSFER, R.string.settings_transfer, R.string.settings_transfer_detail),
    AboutLink(
        SettingsDestination.PRIVACY_POLICY,
        R.string.settings_privacy_policy,
        R.string.settings_privacy_policy_detail,
    ),
    AboutLink(SettingsDestination.TERMS, R.string.settings_terms, R.string.settings_terms_detail),
    AboutLink(SettingsDestination.LICENSES, R.string.settings_licenses, R.string.settings_licenses_detail),
)
