package io.github.gladtbam.koi.feature.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.ui.FocusMemory
import io.github.gladtbam.koi.core.ui.R as UiR
import io.github.gladtbam.koi.core.ui.StatusMessage
import io.github.gladtbam.koi.core.ui.restorableFocus

/** 网格和列表首尾的一行：正在读前一页或下一页，或者读失败时的重试按钮，它在 [focusMemory] 里的 key 是 [LOAD_RETRY_KEY]。 */
@Composable
internal fun LoadStatusRow(
    failed: Boolean,
    failedText: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    focusMemory: FocusMemory? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (failed) {
            Text(text = failedText, style = MaterialTheme.typography.bodyMedium)
            Button(
                onClick = onRetry,
                modifier = if (focusMemory != null) Modifier.restorableFocus(focusMemory, LOAD_RETRY_KEY) else Modifier,
            ) { Text(stringResource(UiR.string.ui_retry)) }
        } else {
            Text(
                text = stringResource(R.string.library_loading),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

internal const val LOAD_RETRY_KEY = "retry"

/** 整页正在读。焦点在 LoadingFocus 上，读屏由它念，这里不再念一遍。 */
@Composable
internal fun PageLoading() = StatusMessage(stringResource(R.string.library_loading), loading = true, spoken = false)
