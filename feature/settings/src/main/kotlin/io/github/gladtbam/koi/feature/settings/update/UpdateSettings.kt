package io.github.gladtbam.koi.feature.settings.update

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ListItem
import androidx.tv.material3.Switch
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.data.update.AvailableUpdate
import io.github.gladtbam.koi.core.data.update.UpdateChannel
import io.github.gladtbam.koi.core.data.update.UpdateDownload
import io.github.gladtbam.koi.core.data.update.UpdateStatus
import io.github.gladtbam.koi.core.ui.FocusMemory
import io.github.gladtbam.koi.core.ui.restorableFocus
import io.github.gladtbam.koi.feature.settings.ContentMaxWidth
import io.github.gladtbam.koi.feature.settings.R
import java.text.DateFormat
import java.util.Date

/** 设置页“关于”里检查更新的几行要显示的东西。 */
data class UpdateSettingsState(
    val status: UpdateStatus = UpdateStatus.Unavailable,
    val download: UpdateDownload = UpdateDownload.None,
    val autoCheck: Boolean = true,
    val testChannel: Boolean = false,
    /** 现在装的版本，比如“0.8.0”“0.8.0 · dd3fc36”。 */
    val installedVersion: String = "",
)

/** 检查更新的几行和更新对话框里的操作。 */
internal class UpdateActions(
    val onCheck: () -> Unit = {},
    val onAutoCheckChange: (Boolean) -> Unit = {},
    val onTestChannelChange: (Boolean) -> Unit = {},
    val onUpdate: (AvailableUpdate) -> Unit = {},
    val onCancel: () -> Unit = {},
    val onReinstall: () -> Unit = {},
    val onSkip: (AvailableUpdate) -> Unit = {},
)

/**
 * “检查更新”一行，以及自动检查、接收测试版两个开关。按“检查更新”时手动检查，找到新版本就打开更新对话框；
 * 已经找到时直接打开。本机构建的调试版只显示不检查更新的说明。
 */
internal fun LazyListScope.updateItems(
    state: UpdateSettingsState,
    actions: UpdateActions,
    focusMemory: FocusMemory,
    onCheck: () -> Unit,
    onOpenUpdate: (AvailableUpdate) -> Unit,
) {
    item {
        ListItem(
            selected = false,
            onClick = {
                when (val status = state.status) {
                    is UpdateStatus.Available -> onOpenUpdate(status.update)
                    UpdateStatus.Unavailable, UpdateStatus.Checking -> Unit
                    else -> onCheck()
                }
            },
            modifier = Modifier
                .padding(top = 8.dp)
                .widthIn(max = ContentMaxWidth)
                .restorableFocus(focusMemory, key = "updateCheck"),
            headlineContent = { Text(stringResource(R.string.settings_update_check)) },
            supportingContent = { Text(updateStatusText(state)) },
        )
    }
    if (state.status == UpdateStatus.Unavailable) return
    item {
        ListItem(
            selected = false,
            onClick = { actions.onAutoCheckChange(!state.autoCheck) },
            modifier = Modifier
                .padding(top = 8.dp)
                .widthIn(max = ContentMaxWidth)
                .restorableFocus(focusMemory, key = "updateAuto"),
            headlineContent = { Text(stringResource(R.string.settings_update_auto)) },
            supportingContent = { Text(stringResource(R.string.settings_update_auto_detail)) },
            trailingContent = { Switch(checked = state.autoCheck, onCheckedChange = null) },
        )
    }
    item {
        ListItem(
            selected = false,
            onClick = { actions.onTestChannelChange(!state.testChannel) },
            modifier = Modifier
                .padding(top = 8.dp)
                .widthIn(max = ContentMaxWidth)
                .restorableFocus(focusMemory, key = "updateTest"),
            headlineContent = { Text(stringResource(R.string.settings_update_test_channel)) },
            supportingContent = { Text(stringResource(R.string.settings_update_test_channel_detail)) },
            trailingContent = { Switch(checked = state.testChannel, onCheckedChange = null) },
        )
    }
}

/** 设置页里按“检查更新”后的进度：按下、开始检查，检查完找到新版本时打开对话框。 */
internal enum class UpdateCheckRequest { NONE, REQUESTED, CHECKING }

/**
 * 设置页里的更新对话框：[update] 不为 null 时显示。只有按“检查更新”时（[request]）找到新版本才自动打开，
 * 改接收测试版时顺带的检查不弹出。
 */
@Composable
internal fun SettingsUpdateDialog(
    state: UpdateSettingsState,
    actions: UpdateActions,
    update: AvailableUpdate?,
    request: UpdateCheckRequest,
    onRequestChange: (UpdateCheckRequest) -> Unit,
    onClose: () -> Unit,
    onOpen: (AvailableUpdate) -> Unit,
) {
    LaunchedEffect(state.status, request) {
        val status = state.status
        when {
            request == UpdateCheckRequest.REQUESTED && status == UpdateStatus.Checking -> onRequestChange(UpdateCheckRequest.CHECKING)
            request == UpdateCheckRequest.CHECKING && status != UpdateStatus.Checking -> {
                onRequestChange(UpdateCheckRequest.NONE)
                if (status is UpdateStatus.Available) onOpen(status.update)
            }
        }
    }
    if (update == null) return
    UpdateDialog(
        update = update,
        installedVersion = state.installedVersion,
        download = state.download,
        onUpdate = { actions.onUpdate(update) },
        onLater = {
            actions.onCancel()
            onClose()
        },
        onSkip = {
            actions.onCancel()
            actions.onSkip(update)
            onClose()
        },
        onCancel = actions.onCancel,
        onReinstall = actions.onReinstall,
    )
}

@Composable
private fun updateStatusText(state: UpdateSettingsState): String {
    val locale = LocalConfiguration.current.locales[0]
    fun time(millis: Long) = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, locale).format(Date(millis))
    val download = state.download
    if (download is UpdateDownload.Downloading) {
        return stringResource(R.string.settings_update_downloading, (download.bytes * 100 / download.total.coerceAtLeast(1)).toInt())
    }
    return when (val status = state.status) {
        UpdateStatus.Unavailable -> stringResource(R.string.settings_update_unavailable)
        is UpdateStatus.Idle -> status.lastCheckedAt?.let { stringResource(R.string.settings_update_last_checked, time(it)) }
            ?: stringResource(R.string.settings_update_never_checked)
        UpdateStatus.Checking -> stringResource(R.string.settings_update_checking)
        is UpdateStatus.UpToDate -> stringResource(R.string.settings_update_up_to_date, time(status.checkedAt))
        is UpdateStatus.Available -> if (status.update.channel == UpdateChannel.TEST) {
            stringResource(R.string.settings_update_available_test, status.update.versionName, status.update.commit.orEmpty())
        } else {
            stringResource(R.string.settings_update_available, status.update.versionName)
        }
        is UpdateStatus.Failed -> stringResource(R.string.settings_update_failed, stringResource(updateErrorText(status.error)))
    }
}
