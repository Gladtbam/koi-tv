package io.github.gladtbam.koi.core.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text

/**
 * 在手机或电脑上打开的局域网地址，地址出来后下面是 [hint]。[urls] 为 null 时还在启动，为空时没连上局域网，
 * [failed] 表示端口打不开，[notAllowed] 表示用户没有允许连接局域网。整块可以获得焦点，进页面时焦点放在这里，
 * 页面从顶上开始显示，不会滚到下面的按钮把地址挡住。
 */
@Composable
fun LanAddress(urls: List<String>?, failed: Boolean, notAllowed: Boolean, hint: String, modifier: Modifier = Modifier) {
    ActionListItem(
        onClick = {},
        modifier = modifier.widthIn(max = ContentMaxWidth),
        headlineContent = {
            Column {
                when {
                    failed -> Text(stringResource(R.string.ui_lan_failed))
                    notAllowed -> Text(stringResource(R.string.ui_lan_not_allowed))
                    urls == null -> Text(stringResource(R.string.ui_lan_starting))
                    urls.isEmpty() -> Text(stringResource(R.string.ui_lan_no_network))
                    else -> {
                        Text(stringResource(R.string.ui_lan_open))
                        LanUrls(urls, Modifier.padding(vertical = 8.dp), MaterialTheme.typography.headlineSmall)
                    }
                }
            }
        },
        supportingContent = if (!failed && !urls.isNullOrEmpty()) {
            { Text(hint) }
        } else {
            null
        },
    )
}

private val ContentMaxWidth = 720.dp
