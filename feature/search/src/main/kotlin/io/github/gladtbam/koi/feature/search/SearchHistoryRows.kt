package io.github.gladtbam.koi.feature.search

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.ui.ActionListItem
import io.github.gladtbam.koi.core.ui.FocusMemory
import io.github.gladtbam.koi.core.ui.LanUrls
import io.github.gladtbam.koi.core.ui.restorableFocus

/** 在手机上输入用的二维码和地址。 */
@Composable
internal fun PhoneInput(urls: List<String>) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = stringResource(R.string.search_phone),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        LanUrls(urls, style = MaterialTheme.typography.titleMedium, compact = true)
    }
}

/** 最近搜过的词，一行一个，最后是清空按钮。 */
internal fun LazyListScope.historyItems(
    history: List<String>,
    focusMemory: FocusMemory,
    onClick: (String) -> Unit,
    onClear: () -> Unit,
) {
    if (history.isEmpty()) return
    item(key = HISTORY_KEY) {
        // 各行放在同一项里，行距比搜索结果小
        Column(modifier = Modifier.padding(resultsPadding())) {
            Text(
                text = stringResource(R.string.search_history),
                modifier = Modifier.padding(bottom = 4.dp),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            history.forEach { query ->
                key(query) {
                    ActionListItem(
                        onClick = { onClick(query) },
                        modifier = Modifier.restorableFocus(focusMemory, key = "$HISTORY_KEY/$query"),
                        headlineContent = { Text(query, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    )
                }
            }
            Button(
                onClick = onClear,
                modifier = Modifier.padding(top = 12.dp).restorableFocus(focusMemory, key = "$HISTORY_KEY-clear"),
            ) {
                Text(stringResource(R.string.search_history_clear))
            }
        }
    }
}
