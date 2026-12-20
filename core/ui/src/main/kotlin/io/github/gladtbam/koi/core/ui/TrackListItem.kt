package io.github.gladtbam.koi.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.tv.material3.ListItem
import androidx.tv.material3.LocalTextStyle
import androidx.tv.material3.RadioButton
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.theme.withoutShadowOnDarkContent

/** 音轨或字幕的一行：单选按钮、名称和补充说明。详情页和播放器的轨道面板共用。 */
@Composable
fun TrackListItem(
    headline: String,
    supporting: String?,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    ListItem(
        selected = selected,
        onClick = onClick,
        enabled = enabled,
        // 播放页面板上的字带阴影，获得焦点的一行变成浅底深字时去掉
        headlineContent = { ItemText(headline) },
        supportingContent = supporting?.let { { ItemText(it) } },
        leadingContent = { RadioButton(selected = selected, onClick = null, enabled = enabled) },
        modifier = modifier,
    )
}

@Composable
private fun ItemText(text: String) {
    Text(
        text = text,
        style = LocalTextStyle.current.withoutShadowOnDarkContent(),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}
