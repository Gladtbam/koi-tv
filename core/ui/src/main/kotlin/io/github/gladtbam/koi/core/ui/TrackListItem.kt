package io.github.gladtbam.koi.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.tv.material3.Checkbox
import androidx.tv.material3.CheckboxDefaults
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
    /** 可以选几项：前面画方框，不是圆圈。 */
    multiple: Boolean = false,
) {
    // 播放页面板上的字带阴影，获得焦点的一行变成浅底深字时去掉
    val headlineContent: @Composable () -> Unit = { ItemText(headline) }
    val supportingContent: (@Composable () -> Unit)? = supporting?.let { { ItemText(it, maxLines = 3) } }
    if (!showRadio) {
        ActionListItem(onClick, headlineContent, modifier, enabled, supportingContent)
        return
    }
    ListItem(
        // 可以选几项时不另外换底色：挨着的几行会连成一片，方框里的勾已经看得出来
        selected = selected && !multiple,
        onClick = onClick,
        enabled = enabled,
        headlineContent = headlineContent,
        supportingContent = supportingContent,
        leadingContent = { if (multiple) TrackCheckbox(selected, enabled) else TrackRadio(selected, enabled) },
        modifier = if (multiple) modifier.checkable(selected) else modifier,
    )
}

/** 读屏念成复选框。电视上常见的 TalkBack 版本在按下后不念新的状态，另外写上。 */
@Composable
private fun Modifier.checkable(checked: Boolean): Modifier {
    val state = stringResource(if (checked) R.string.ui_checked else R.string.ui_unchecked)
    return semantics {
        role = Role.Checkbox
        toggleableState = ToggleableState(checked)
        stateDescription = state
    }.spokenWhenChanged(state)
}

@Composable
private fun TrackCheckbox(checked: Boolean, enabled: Boolean) {
    val content = LocalContentColor.current
    val colors = MaterialTheme.colorScheme
    val focused = content.copy(alpha = 1f) == colors.inverseOnSurface
    // 和圆圈一样，只用第一次给它的颜色
    key(content) {
        Checkbox(
            checked = checked,
            onCheckedChange = null,
            enabled = enabled,
            colors = CheckboxDefaults.colors(
                checkedColor = if (focused) colors.inversePrimary else colors.primary,
                uncheckedColor = content,
                // 获得焦点时方框在深色和浅色主题里都是浅的，勾用深的那个颜色
                checkmarkColor = if (focused) {
                    minOf(
                        colors.inverseSurface,
                        colors.inverseOnSurface,
                        compareBy { it.luminance() },
                    )
                } else {
                    colors.surface
                },
            ),
        )
    }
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
                selectedColor = if (content.copy(alpha = 1f) == colors.inverseOnSurface) {
                    colors.inversePrimary
                } else {
                    colors.primary
                },
                unselectedColor = content,
            ),
        )
    }
}

@Composable
private fun ItemText(text: String, maxLines: Int = 1) {
    Text(
        text = text,
        style = LocalTextStyle.current.withoutShadowOnDarkContent(),
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}
