package io.github.gladtbam.koi.feature.settings.telemetry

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
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.model.PendingCrash
import io.github.gladtbam.koi.core.ui.tryRequestFocus
import io.github.gladtbam.koi.feature.settings.R

/**
 * 打开 Koi 时的询问：第一次打开问开不开错误报告；没开时崩溃过，问这一份发不发。
 * [suppressed] 为 true 时先不显示，比如用户正从询问里打开隐私政策在看。
 */
@Composable
fun TelemetryPrompt(
    onOpenPrivacyPolicy: () -> Unit,
    suppressed: Boolean,
    viewModel: TelemetryPromptViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    if (suppressed) return
    when (val current = state) {
        TelemetryPromptState.None -> Unit
        TelemetryPromptState.AskConsent -> ConsentDialog(
            onEnable = { viewModel.setConsent(true) },
            // 按返回键也当作不开启，不再每次打开都问
            onDecline = { viewModel.setConsent(false) },
            onOpenPrivacyPolicy = onOpenPrivacyPolicy,
        )
        is TelemetryPromptState.AskSendCrash -> CrashDialog(
            crash = current.crash,
            onSend = viewModel::sendCrash,
            onDiscard = viewModel::discardCrash,
            onAlwaysSend = { viewModel.setConsent(true) },
        )
    }
}

@Composable
private fun ConsentDialog(onEnable: () -> Unit, onDecline: () -> Unit, onOpenPrivacyPolicy: () -> Unit) {
    PromptDialog(onDismiss = onDecline) { initialFocus ->
        Text(stringResource(R.string.telemetry_consent_title), style = MaterialTheme.typography.titleLarge)
        Text(stringResource(R.string.telemetry_consent_body), style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = onEnable) { Text(stringResource(R.string.telemetry_consent_enable)) }
            // 默认焦点在“不开启”：按一下确认键不会就开启了
            Button(onClick = onDecline, modifier = Modifier.focusRequester(initialFocus)) {
                Text(stringResource(R.string.telemetry_consent_decline))
            }
            OutlinedButton(onClick = onOpenPrivacyPolicy) { Text(stringResource(R.string.settings_privacy_policy)) }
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

@Composable
private fun PromptDialog(onDismiss: () -> Unit, content: @Composable (initialFocus: FocusRequester) -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(dismissOnClickOutside = false)) {
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            withFrameNanos { }
            focus.tryRequestFocus()
        }
        Column(
            modifier = Modifier
                .widthIn(max = 640.dp)
                .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(16.dp))
                .padding(horizontal = 40.dp, vertical = 32.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            content(focus)
        }
    }
}
