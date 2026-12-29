package io.github.gladtbam.koi.feature.settings.update

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.ui.PromptDialog
import io.github.gladtbam.koi.core.ui.WatchProgressBar
import io.github.gladtbam.koi.core.ui.spokenList
import io.github.gladtbam.koi.core.ui.spokenNow
import io.github.gladtbam.koi.core.ui.spokenProgress
import io.github.gladtbam.koi.core.ui.tryRequestFocus
import io.github.gladtbam.koi.feature.settings.R
import io.github.gladtbam.koi.feature.settings.fonts.megabytes
import java.text.DateFormat
import java.util.Date

/**
 * 有新版本时的对话框：版本、发布日期和安装包大小，下载进度，以及核对的结果。安装的进度和结果由系统的安装界面显示。
 * 打开 Koi 时的提示和设置页的“检查更新”共用。
 *
 * @param installedVersion 现在装的版本，比如“0.8.0”“0.8.0 · dd3fc36”
 * @param onLater 以后再说，也用于下载失败或打开系统的安装界面后关掉对话框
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
    PromptDialog(
        spoken = spokenList(title, version),
        onDismiss = if (busy) onCancel else onLater,
        maxWidth = 720.dp,
    ) { initialFocus ->
        // 到了下一步，焦点放回第一个按钮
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
                stringResource(
                    R.string.update_details,
                    DateFormat.getDateInstance(DateFormat.LONG, locale).format(Date(published)),
                    size,
                )
            } ?: stringResource(R.string.update_details_size, size),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        when (download) {
            UpdateDownload.None -> Text(
                stringResource(R.string.update_permission_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            is UpdateDownload.Downloading, UpdateDownload.Verifying -> {
                val percent = (downloadedFraction(download) * 100).toInt()
                val status = if (download is UpdateDownload.Downloading) {
                    stringResource(
                        R.string.update_downloading,
                        percent,
                        megabytes(download.bytes),
                        megabytes(download.total),
                    )
                } else {
                    stringResource(R.string.update_verifying)
                }
                // 按下“更新”以后焦点不动，读屏自己不会念到了哪一步
                Text(
                    status,
                    Modifier.spokenNow(spokenProgress(download::class, percent, status)),
                    style = MaterialTheme.typography.bodyMedium,
                )
                WatchProgressBar(
                    downloadedFraction(download),
                    Modifier.padding(vertical = 4.dp),
                    track = KoiTheme.colors.progressTrack,
                )
            }
            UpdateDownload.Installing -> {
                val installing = stringResource(R.string.update_installing)
                Text(installing, Modifier.spokenNow(installing), style = MaterialTheme.typography.bodyMedium)
            }
            is UpdateDownload.Failed -> {
                val failed = stringResource(R.string.update_failed, stringResource(updateErrorText(download.error)))
                Text(
                    failed,
                    modifier = Modifier.spokenNow(failed),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        val buttons = when (download) {
            UpdateDownload.None ->
                listOf(
                    R.string.update_install to onUpdate,
                    R.string.update_later to onLater,
                    R.string.update_skip to onSkip,
                )
            is UpdateDownload.Downloading, UpdateDownload.Verifying -> listOf(R.string.update_cancel to onCancel)
            UpdateDownload.Installing -> listOf(
                R.string.update_reopen_installer to onReinstall,
                R.string.update_close to onLater,
            )
            is UpdateDownload.Failed -> listOf(R.string.update_retry to onUpdate, R.string.update_close to onLater)
        }
        // 各步的第一个按钮是同一个，只换文字和操作：换掉按钮的话，新按钮拿到焦点时常常不高亮
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            buttons.forEachIndexed { index, (label, onClick) ->
                if (index == 0) {
                    Button(onClick = onClick, modifier = Modifier.focusRequester(initialFocus)) {
                        Text(stringResource(label))
                    }
                } else {
                    OutlinedButton(onClick = onClick) { Text(stringResource(label)) }
                }
            }
        }
    }
}

/** 下载了多少，0 到 1；在核对时已经下完。 */
internal fun downloadedFraction(download: UpdateDownload): Float = when (download) {
    is UpdateDownload.Downloading -> (download.bytes.toFloat() / download.total.coerceAtLeast(1)).coerceIn(0f, 1f)
    UpdateDownload.Verifying, UpdateDownload.Installing -> 1f
    UpdateDownload.None, is UpdateDownload.Failed -> 0f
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
