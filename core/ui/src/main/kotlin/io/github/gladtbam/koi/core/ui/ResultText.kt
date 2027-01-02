package io.github.gladtbam.koi.core.ui

import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text

/** 按了按钮以后的结果，写在按钮下面。[result] 变了时滚到看得见的地方，[scrollsTo] 是 false 时不滚。 */
@Composable
fun ResultText(text: String, failed: Boolean, result: Any = text, scrollsTo: Boolean = true) {
    val shown = remember { BringIntoViewRequester() }
    LaunchedEffect(result) { if (scrollsTo) shown.bringIntoView() }
    Text(
        text = text,
        modifier = Modifier.bringIntoViewRequester(shown),
        style = MaterialTheme.typography.bodyLarge,
        color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
