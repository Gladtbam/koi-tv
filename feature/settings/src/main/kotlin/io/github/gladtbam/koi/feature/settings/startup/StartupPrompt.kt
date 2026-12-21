package io.github.gladtbam.koi.feature.settings.startup

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Button
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Switch
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.model.PendingCrash
import io.github.gladtbam.koi.core.ui.tryRequestFocus
import io.github.gladtbam.koi.feature.settings.R
import io.github.gladtbam.koi.feature.settings.update.UpdateDialog

/**
 * 打开 Koi 时的提示：第一次打开时的说明页（不要求同意，有错误报告功能时带开关）；
 * 没开错误报告时崩溃过，问这一份发不发；自动检查找到了新版本时提示更新。
 * [suppressed] 为 true 时先不显示，比如用户正从说明页打开隐私政策在看。
 */
@Composable
fun StartupPrompt(
    onOpenPrivacyPolicy: () -> Unit,
    onOpenTerms: () -> Unit,
    suppressed: Boolean,
    viewModel: StartupPromptViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val download by viewModel.updateDownload.collectAsStateWithLifecycle()
    // 放在 suppressed 判断之前：去看隐私政策再回来，开关保持原样
    var errorReportsOn by rememberSaveable { mutableStateOf(false) }
    if (suppressed) return
    when (val current = state) {
        StartupPromptState.None -> Unit
        is StartupPromptState.Notice -> NoticeDialog(
            errorReportsAvailable = current.errorReportsAvailable,
            errorReportsOn = errorReportsOn,
            onToggleErrorReports = { errorReportsOn = !errorReportsOn },
            // 按返回键和按“继续”一样，开关照页面上显示的记
            onContinue = { viewModel.continueFromNotice(current.errorReportsAvailable && errorReportsOn) },
            onOpenPrivacyPolicy = onOpenPrivacyPolicy,
            onOpenTerms = onOpenTerms,
        )
        is StartupPromptState.SendCrash -> CrashDialog(
            crash = current.crash,
            onSend = viewModel::sendCrash,
            onDiscard = viewModel::discardCrash,
            onAlwaysSend = viewModel::alwaysSend,
        )
        is StartupPromptState.Update -> UpdateDialog(
            update = current.update,
            installedVersion = viewModel.installedVersion,
            download = download,
            onUpdate = { viewModel.startUpdate(current.update) },
            onLater = viewModel::updateLater,
            onSkip = { viewModel.skipUpdate(current.update) },
            onCancel = viewModel::cancelUpdate,
            onReinstall = viewModel::reinstallUpdate,
        )
    }
}

@Composable
private fun NoticeDialog(
    errorReportsAvailable: Boolean,
    errorReportsOn: Boolean,
    onToggleErrorReports: () -> Unit,
    onContinue: () -> Unit,
    onOpenPrivacyPolicy: () -> Unit,
    onOpenTerms: () -> Unit,
) {
    PromptDialog(onDismiss = onContinue, maxWidth = 760.dp) { initialFocus ->
        Text(stringResource(R.string.startup_notice_title), style = MaterialTheme.typography.titleLarge)
        Text(stringResource(R.string.startup_notice_server), style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(R.string.startup_notice_other), style = MaterialTheme.typography.bodyMedium)
        if (errorReportsAvailable) {
            ListItem(
                selected = false,
                onClick = onToggleErrorReports,
                headlineContent = { Text(stringResource(R.string.settings_error_reports)) },
                supportingContent = { Text(stringResource(R.string.telemetry_consent_body)) },
                trailingContent = { Switch(checked = errorReportsOn, onCheckedChange = null) },
            )
        } else {
            Text(stringResource(R.string.startup_notice_no_data), style = MaterialTheme.typography.bodyMedium)
        }
        Text(stringResource(R.string.startup_notice_license), style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            // 焦点默认在“继续”：错误报告开关默认关，直接按确认键不会开启
            Button(onClick = onContinue, modifier = Modifier.focusRequester(initialFocus)) {
                Text(stringResource(R.string.startup_notice_continue))
            }
            OutlinedButton(onClick = onOpenPrivacyPolicy) { Text(stringResource(R.string.settings_privacy_policy)) }
            OutlinedButton(onClick = onOpenTerms) { Text(stringResource(R.string.settings_terms)) }
        }
    }
}

@Composable
private fun CrashDialog(crash: PendingCrash, onSend: () -> Unit, onDiscard: () -> Unit, onAlwaysSend: () -> Unit) {
    PromptDialog(onDismiss = onDiscard) { initialFocus ->
        Text(stringResource(R.string.telemetry_crash_title), style = MaterialTheme.typography.titleLarge)
        Text(stringResource(R.string.telemetry_crash_body), style = MaterialTheme.typography.bodyMedium)
        Text(
            text = crash.summary,
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 4,
        )
        Text(stringResource(R.string.telemetry_crash_contents), style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = onSend, modifier = Modifier.focusRequester(initialFocus)) {
                Text(stringResource(R.string.telemetry_crash_send))
            }
            Button(onClick = onDiscard) { Text(stringResource(R.string.telemetry_crash_discard)) }
            OutlinedButton(onClick = onAlwaysSend) { Text(stringResource(R.string.telemetry_crash_always)) }
        }
    }
}

/** 打开 Koi 时各种提示共用的对话框：不能点外面关掉，打开时焦点放在 [content] 给的第一个按钮上。 */
@Composable
internal fun PromptDialog(
    onDismiss: () -> Unit,
    maxWidth: Dp = 640.dp,
    content: @Composable (initialFocus: FocusRequester) -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(dismissOnClickOutside = false, usePlatformDefaultWidth = false),
    ) {
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            withFrameNanos { }
            focus.tryRequestFocus()
        }
        Column(
            modifier = Modifier
                .widthIn(max = maxWidth)
                .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(16.dp))
                .padding(horizontal = 40.dp, vertical = 32.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            content(focus)
        }
    }
}
