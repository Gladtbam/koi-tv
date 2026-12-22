package io.github.gladtbam.koi.feature.settings.lan

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.data.lan.LanPageState
import io.github.gladtbam.koi.feature.settings.ContentMaxWidth
import io.github.gladtbam.koi.feature.settings.R

/**
 * 在手机或电脑上打开的地址，地址出来后下面是 [hint]。整块可以获得焦点，进页面时焦点放在这里，
 * 页面从顶上开始显示，不会滚到下面的按钮把地址挡住。
 */
@Composable
internal fun LanAddress(state: LanPageState, hint: String, modifier: Modifier = Modifier) {
    val urls = (state as? LanPageState.Ready)?.urls.orEmpty()
    ListItem(
        selected = false,
        onClick = {},
        modifier = modifier.widthIn(max = ContentMaxWidth),
        headlineContent = {
            Column {
                when {
                    state == LanPageState.Starting -> Text(stringResource(R.string.lan_starting))
                    state == LanPageState.Failed -> Text(stringResource(R.string.lan_failed))
                    urls.isEmpty() -> Text(stringResource(R.string.lan_no_network))
                    else -> {
                        Text(stringResource(R.string.lan_open))
                        urls.forEach { url ->
                            Text(
                                text = url,
                                modifier = Modifier.padding(vertical = 4.dp),
                                style = MaterialTheme.typography.headlineSmall,
                            )
                        }
                    }
                }
            }
        },
        supportingContent = if (urls.isNotEmpty()) {
            { Text(hint) }
        } else {
            null
        },
    )
}
