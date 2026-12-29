package io.github.gladtbam.koi.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.RefuseRemoteInput
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.model.ServerCertificate
import java.text.DateFormat
import java.util.Date

/** 电视验证不了服务器的证书时，给出指纹，问用户信不信任这一张。 */
@Composable
fun CertificateDialog(certificate: ServerCertificate, onTrust: () -> Unit, onDismiss: () -> Unit) {
    RefuseRemoteInput()
    val changed = certificate.replacesTrusted
    val title = stringResource(if (changed) R.string.ui_certificate_changed_title else R.string.ui_certificate_title)
    val body =
        stringResource(
            if (changed) R.string.ui_certificate_changed_body else R.string.ui_certificate_body,
            certificate.endpoint,
        )
    PromptDialog(spoken = spokenList(title, body), onDismiss = onDismiss, maxWidth = 760.dp) { initialFocus ->
        Text(
            title,
            style = MaterialTheme.typography.titleLarge,
        )
        Text(
            body,
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            fingerprintText(certificate.sha256),
            style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
        )
        val locale = LocalConfiguration.current.locales[0]
        val date = remember(locale) { DateFormat.getDateInstance(DateFormat.LONG, locale) }
        val now = remember { System.currentTimeMillis() }
        val validNow = now in certificate.validFromMillis..certificate.validUntilMillis
        Text(
            stringResource(
                R.string.ui_certificate_details,
                certificate.subject,
                date.format(Date(certificate.validFromMillis)),
                date.format(Date(certificate.validUntilMillis)),
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        // 不少盒子刚开机时日期是错的，正常的证书也会验证不了
        Text(
            if (validNow) {
                stringResource(R.string.ui_certificate_scope)
            } else {
                stringResource(R.string.ui_certificate_check_clock, date.format(Date(now)))
            },
            style = MaterialTheme.typography.bodySmall,
            color = if (validNow) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            // 焦点默认在“不信任”，连按确认键不会误点
            Button(onClick = onDismiss, modifier = Modifier.focusRequester(initialFocus)) {
                Text(stringResource(R.string.ui_certificate_reject))
            }
            OutlinedButton(onClick = onTrust) { Text(stringResource(R.string.ui_certificate_trust)) }
        }
    }
}

/** 和浏览器里显示的写法一样：大写，每两位一个冒号，分成两行。 */
internal fun fingerprintText(sha256: String): String =
    sha256.uppercase().chunked(2).chunked(16).joinToString("\n") { it.joinToString(":") }

@Preview(device = "id:tv_1080p")
@Composable
private fun CertificateDialogPreview() {
    KoiTheme {
        CertificateDialog(
            certificate = ServerCertificate(
                endpoint = "192.168.1.10:8920",
                sha256 = "3f".repeat(32),
                subject = "jellyfin.local",
                validFromMillis = 1_700_000_000_000,
                validUntilMillis = 2_000_000_000_000,
                replacesTrusted = false,
            ),
            onTrust = {},
            onDismiss = {},
        )
    }
}
