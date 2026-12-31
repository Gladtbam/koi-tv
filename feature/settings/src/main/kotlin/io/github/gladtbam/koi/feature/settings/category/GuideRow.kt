package io.github.gladtbam.koi.feature.settings.category

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.ui.PromptDialog
import io.github.gladtbam.koi.core.ui.R as UiR
import io.github.gladtbam.koi.core.ui.ScannableUrl
import io.github.gladtbam.koi.core.ui.spokenList
import io.github.gladtbam.koi.feature.settings.R

/** 网站上的使用说明：按下显示二维码，用手机看。 */
@Composable
internal fun GuideRow(modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    val title = stringResource(R.string.settings_guide)
    LinkSettingRow(
        title = title,
        detail = stringResource(R.string.settings_guide_detail),
        onClick = { open = true },
        modifier = modifier,
    )
    if (!open) return
    val url = stringResource(UiR.string.ui_guide_url)
    val address = url.substringAfter("://")
    val scan = stringResource(R.string.settings_guide_scan)
    PromptDialog(spoken = spokenList(title, scan, address), onDismiss = { open = false }) { initialFocus ->
        Text(title, style = MaterialTheme.typography.titleLarge)
        ScannableUrl(url) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(scan, style = MaterialTheme.typography.bodyLarge)
                Text(
                    text = address,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Button(onClick = { open = false }, modifier = Modifier.focusRequester(initialFocus)) {
            Text(stringResource(R.string.update_close))
        }
    }
}
