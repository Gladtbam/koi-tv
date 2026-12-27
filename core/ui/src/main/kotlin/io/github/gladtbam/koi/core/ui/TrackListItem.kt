package io.github.gladtbam.koi.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.tv.material3.ListItem
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.LocalTextStyle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.RadioButton
import androidx.tv.material3.RadioButtonDefaults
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
    /** 为 false 时不画前面的单选圆圈：列的是要执行的操作，不是在几项里选一项。 */
    showRadio: Boolean = true,
) {
    // 播放页面板上的字带阴影，获得焦点的一行变成浅底深字时去掉
    val headlineContent: @Composable () -> Unit = { ItemText(headline) }
    val supportingContent: (@Composable () -> Unit)? = supporting?.let { { ItemText(it) } }
    if (!showRadio) {
        ActionListItem(onClick, headlineContent, modifier, enabled, supportingContent)
        return
    }
    ListItem(
        selected = selected,
        onClick = onClick,
        enabled = enabled,
        headlineContent = headlineContent,
        supportingContent = supportingContent,
        leadingContent = { TrackRadio(selected, enabled) },
        modifier = modifier,
    )
}

/** 圆圈的颜色跟着这一行：获得焦点时整行反色，默认的颜色在上面看不清。 */
@Composable
private fun TrackRadio(selected: Boolean, enabled: Boolean) {
    val content = LocalContentColor.current
    val colors = MaterialTheme.colorScheme
    // RadioButton 只用第一次给它的颜色
    key(content) {
        RadioButton(
            selected = selected,
            onClick = null,
            enabled = enabled,
            colors = RadioButtonDefaults.colors(
                selectedColor = if (content.copy(alpha = 1f) == colors.inverseOnSurface) colors.inversePrimary else colors.primary,
                unselectedColor = content,
            ),
        )
    }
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
