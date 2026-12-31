package io.github.gladtbam.koi.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.model.ServerError

/** 是连接的问题，可以按使用说明自己检查；读到了服务器、只是没给内容的不算。 */
internal val ServerError.isAboutConnection: Boolean
    get() = isUnreachable || this == ServerError.SECURE_CONNECTION_FAILED

/** 连不上服务器时，手机扫码打开网站上讲怎么处理的那一页。别的错误，或者知道服务器正在重启时不显示。 */
@Composable
fun ConnectionHelp(error: ServerError, modifier: Modifier = Modifier) {
    if (!error.isAboutConnection || LocalServerDown.current != null) return
    val url = stringResource(R.string.ui_connection_help_url)
    ScannableUrl(url, modifier, compact = true) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.ui_connection_help), style = MaterialTheme.typography.bodyMedium)
            Text(
                text = url.substringAfter("://"),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
