package io.github.gladtbam.koi.feature.settings.update

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.data.update.AvailableUpdate
import io.github.gladtbam.koi.core.data.update.UpdateChannel
import io.github.gladtbam.koi.core.data.update.UpdateDownload
import io.github.gladtbam.koi.core.data.update.UpdateError
import io.github.gladtbam.koi.core.ui.PromptDialog
import io.github.gladtbam.koi.core.ui.spokenList
import io.github.gladtbam.koi.core.ui.spokenNow
import io.github.gladtbam.koi.core.ui.tryRequestFocus
import io.github.gladtbam.koi.feature.settings.R
import io.github.gladtbam.koi.feature.settings.fonts.megabytes
import java.text.DateFormat
import java.util.Date

/**
 * 有新版本时的对话框：版本、发布日期和安装包大小，下载进度，以及核对、安装的结果。
 * 打开 Koi 时的提示和设置页的“检查更新”共用。
 *
 * @param installedVersion 现在装的版本，比如“0.8.0”“0.8.0 · dd3fc36”
 * @param onLater 以后再说，也用于安装失败或交给系统后关掉对话框
 * @param onReinstall 系统的安装界面被关掉后重新打开
 */
@Composable
internal fun UpdateDialog(
    update: AvailableUpdate,
    installedVersion: String,
    download: UpdateDownload,
    onUpdate: () -> Unit,
    onLater: () -> Unit,
    onSkip: () -> Unit,
    onCancel: () -> Unit,
    onReinstall: () -> Unit,
) {
    val busy = download is UpdateDownload.Downloading || download is UpdateDownload.Verifying
    // 下载中按返回键取消下载，其他时候和“以后再说”一样
    val test = update.channel == UpdateChannel.TEST
    val title = stringResource(if (test) R.string.update_title_test else R.string.update_title)
    val version = if (test) {
        stringResource(R.string.update_version_test, update.versionName, update.commit.orEmpty(), installedVersion)
    } else {
        stringResource(R.string.update_version, update.versionName, installedVersion)
    }
    PromptDialog(spoken = spokenList(title, version), onDismiss = if (busy) onCancel else onLater, maxWidth = 720.dp) { initialFocus ->
        // 进度变化时按钮换了，焦点放回这一步的第一个按钮
        LaunchedEffect(download::class) {
            withFrameNanos { }
            initialFocus.tryRequestFocus()
        }
        Text(title, style = MaterialTheme.typography.titleLarge)
        Text(
            version,
            style = MaterialTheme.typography.bodyMedium,
        )
        val locale = LocalConfiguration.current.locales[0]
        val size = megabytes(update.apk.sizeBytes)
        Text(
            update.publishedAt?.let { published ->
                stringResource(R.string.update_details, DateFormat.getDateInstance(DateFormat.LONG, locale).format(Date(published)), size)
            } ?: stringResource(R.string.update_details_size, size),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        when (download) {
            UpdateDownload.None -> {
                Text(
                    stringResource(R.string.update_permission_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = onUpdate, modifier = Modifier.focusRequester(initialFocus)) {
                        Text(stringResource(R.string.update_install))
                    }
                    OutlinedButton(onClick = onLater) { Text(stringResource(R.string.update_later)) }
                    OutlinedButton(onClick = onSkip) { Text(stringResource(R.string.update_skip)) }
                }
            }
            is UpdateDownload.Downloading, UpdateDownload.Verifying -> {
                Text(
                    if (download is UpdateDownload.Downloading) {
                        stringResource(
                            R.string.update_downloading,
                            (download.bytes * 100 / download.total.coerceAtLeast(1)).toInt(),
                            megabytes(download.bytes),
                            megabytes(download.total),
                        )
                    } else {
                        stringResource(R.string.update_verifying)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(8.dp))
                Button(onClick = onCancel, modifier = Modifier.focusRequester(initialFocus)) {
                    Text(stringResource(R.string.update_cancel))
                }
            }
            UpdateDownload.Installing -> {
                Text(stringResource(R.string.update_installing), style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = onReinstall, modifier = Modifier.focusRequester(initialFocus)) {
                        Text(stringResource(R.string.update_reopen_installer))
                    }
                    OutlinedButton(onClick = onLater) { Text(stringResource(R.string.update_close)) }
                }
            }
            is UpdateDownload.Failed -> {
                val failed = stringResource(R.string.update_failed, stringResource(updateErrorText(download.error)))
                Text(
                    failed,
                    modifier = Modifier.spokenNow(failed),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = onUpdate, modifier = Modifier.focusRequester(initialFocus)) {
                        Text(stringResource(R.string.update_retry))
                    }
                    OutlinedButton(onClick = onLater) { Text(stringResource(R.string.update_close)) }
                }
            }
        }
    }
}

/** 现在装的版本，显示用：CI 构建带上提交号。 */
internal fun installedVersionText(version: String, commit: String?): String =
    commit?.let { "$version · $it" } ?: version

@StringRes
internal fun updateErrorText(error: UpdateError): Int = when (error) {
    UpdateError.NETWORK -> R.string.update_error_network
    UpdateError.TEST_UNAVAILABLE -> R.string.update_error_test_unavailable
    UpdateError.NO_APK -> R.string.update_error_no_apk
    UpdateError.NO_CHECKSUM -> R.string.update_error_no_checksum
    UpdateError.CHECKSUM -> R.string.update_error_checksum
    UpdateError.NO_SPACE -> R.string.update_error_no_space
    UpdateError.INVALID_APK -> R.string.update_error_invalid_apk
    UpdateError.SIGNATURE -> R.string.update_error_signature
    UpdateError.INSTALL -> R.string.update_error_install
}
