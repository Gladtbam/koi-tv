package io.github.gladtbam.koi.feature.settings.quickconnect

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.RefuseRemoteInput
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.ui.EnterPinDialog
import io.github.gladtbam.koi.core.ui.NumberDialog
import io.github.gladtbam.koi.core.ui.PromptDialog
import io.github.gladtbam.koi.core.ui.spokenList
import io.github.gladtbam.koi.core.ui.spokenNow
import io.github.gladtbam.koi.feature.settings.R

/** 批准快速连接的几个对话框：PIN、代码、确认、结果，一步换一个。 */
@Composable
internal fun QuickConnectApprovalDialogs(viewModel: QuickConnectApprovalViewModel) {
    val step by viewModel.step.collectAsStateWithLifecycle()
    val current = step ?: return
    RefuseRemoteInput()
    val userName = current.session.userName
    val serverName = current.session.server.name
    when (current) {
        is ApprovalStep.EnterPin -> EnterPinDialog(
            userName = userName,
            onPin = viewModel::enterPin,
            onDismiss = viewModel::dismiss,
        )
        is ApprovalStep.EnterCode -> CodeDialog(onCode = viewModel::enterCode, onDismiss = viewModel::dismiss)
        is ApprovalStep.Confirm -> ApprovalPrompt(
            title = stringResource(R.string.quick_connect_confirm_title, userName),
            body = stringResource(R.string.quick_connect_confirm_body, spaced(current.code), userName, serverName),
            spokenBody = stringResource(
                R.string.quick_connect_confirm_body,
                digitByDigit(current.code),
                userName,
                serverName,
            ),
            // 焦点先在“重新输入”上，连着按确认键不会批准
            first = R.string.quick_connect_retype to viewModel::retype,
            second = R.string.quick_connect_approve to viewModel::approve,
            onDismiss = viewModel::dismiss,
        )
        is ApprovalStep.Sending -> ApprovalPrompt(
            title = stringResource(R.string.quick_connect_sending),
            body = null,
            onDismiss = viewModel::dismiss,
        )
        is ApprovalStep.Approved -> ApprovalPrompt(
            title = stringResource(R.string.quick_connect_approved),
            body = stringResource(R.string.quick_connect_approved_body, userName),
            first = R.string.quick_connect_done to viewModel::dismiss,
            onDismiss = viewModel::dismiss,
        )
        is ApprovalStep.Failed -> if (current.error == null) {
            ApprovalPrompt(
                title = stringResource(R.string.quick_connect_wrong_code),
                body = stringResource(R.string.quick_connect_wrong_code_body),
                first = R.string.quick_connect_retype to viewModel::retype,
                second = R.string.quick_connect_close to viewModel::dismiss,
                onDismiss = viewModel::dismiss,
            )
        } else {
            ApprovalPrompt(
                title = stringResource(R.string.quick_connect_failed),
                body = stringResource(failureText(current.error)),
                first = R.string.quick_connect_close to viewModel::dismiss,
                onDismiss = viewModel::dismiss,
            )
        }
    }
}

/** 输入另一台设备上显示的代码，输满自动到下一步。代码不是秘密，照样显示出来，好核对。 */
@Composable
private fun CodeDialog(onCode: (String) -> Unit, onDismiss: () -> Unit) {
    var typed by remember { mutableStateOf("") }
    NumberDialog(
        title = stringResource(R.string.quick_connect_code),
        note = stringResource(R.string.quick_connect_code_note),
        isError = false,
        onDigit = { digit ->
            if (typed.length < CODE_LENGTH) {
                typed += digit
                if (typed.length == CODE_LENGTH) onCode(typed)
            }
        },
        onDelete = { typed = typed.dropLast(1) },
        onDismiss = onDismiss,
    ) {
        Text(
            text = spaced(typed.padEnd(CODE_LENGTH, '–')),
            modifier = Modifier.spokenNow(digitByDigit(typed).ifEmpty { null }),
            style = MaterialTheme.typography.displaySmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

/** [first]、[second] 是按钮的文字和动作，焦点先在 [first] 上；都没有时只是等着。 */
@Composable
private fun ApprovalPrompt(
    title: String,
    body: String?,
    onDismiss: () -> Unit,
    spokenBody: String? = body,
    first: Pair<Int, () -> Unit>? = null,
    second: Pair<Int, () -> Unit>? = null,
) {
    PromptDialog(spoken = spokenList(title, spokenBody), onDismiss = onDismiss, maxWidth = 760.dp) { initialFocus ->
        Text(text = title, style = MaterialTheme.typography.titleLarge)
        if (body != null) {
            Text(
                text = body,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (first == null) return@PromptDialog
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = first.second, modifier = Modifier.focusRequester(initialFocus)) {
                Text(stringResource(first.first))
            }
            second?.let { (text, onClick) -> OutlinedButton(onClick = onClick) { Text(stringResource(text)) } }
        }
    }
}

@StringRes
private fun failureText(error: ServerError): Int = when (error) {
    ServerError.QUICK_CONNECT_DISABLED -> R.string.quick_connect_disabled
    ServerError.UNREACHABLE -> R.string.quick_connect_unreachable
    else -> R.string.quick_connect_refused
}

/** 中间空开，和另一台设备上的对着看时不容易看错。 */
private fun spaced(code: String): String = code.chunked(CODE_LENGTH / 2).joinToString(" ")

/** 读屏一个个地念，不念成十几万。 */
private fun digitByDigit(code: String): String = code.toList().joinToString(" ")

/** Jellyfin 的代码固定是 6 位数字。 */
private const val CODE_LENGTH = 6
