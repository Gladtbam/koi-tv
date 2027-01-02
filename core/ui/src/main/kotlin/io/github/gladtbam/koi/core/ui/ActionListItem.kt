package io.github.gladtbam.koi.core.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.ProvideTextStyle
import androidx.tv.material3.Surface
import androidx.tv.material3.Switch
import io.github.gladtbam.koi.core.designsystem.theme.withoutShadowOnDarkContent

/**
 * 按下去做一件事的一行：打开面板、进下一页、切换开关。在几项里选一项的用 `ListItem` 或 [TrackListItem]。
 *
 * 外观和 `ListItem` 一样。放在画面上的面板里时字有阴影，有焦点的一行变成浅底深字，这里会去掉。
 * `ListItem` 总带着选中状态，读屏每一行都会先念一句“未选择”，用在这里会让人误会。
 */
@Composable
fun ActionListItem(
    onClick: () -> Unit,
    headlineContent: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    supportingContent: (@Composable () -> Unit)? = null,
    leadingContent: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val minHeight = when {
        supportingContent != null -> 64.dp
        leadingContent != null -> 56.dp
        else -> 48.dp
    }
    Surface(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        onLongClick = onLongClick.takeUnless { LocalInterfaceEffects.current.simple },
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.Transparent,
            contentColor = colors.onSurface,
            focusedContainerColor = colors.inverseSurface,
            focusedContentColor = colors.inverseOnSurface,
            pressedContainerColor = colors.inverseSurface,
            pressedContentColor = colors.inverseOnSurface,
            disabledContainerColor = Color.Transparent,
            disabledContentColor = colors.onSurface,
        ),
        // 很多行和屏幕一样宽，放大得多了文字会左右跳，还会盖住两边的内容
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f),
    ) {
        Row(
            modifier = Modifier.defaultMinSize(minHeight = minHeight).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leadingContent != null) {
                Box(
                    modifier = Modifier.padding(end = 8.dp).defaultMinSize(minWidth = 32.dp, minHeight = 32.dp),
                    contentAlignment = Alignment.Center,
                ) { Dimmed(content = leadingContent) }
            }
            Column(modifier = Modifier.weight(1f)) {
                ProvideTextStyle(typography.titleMedium.withoutShadowOnDarkContent(), headlineContent)
                if (supportingContent !=
                    null
                ) {
                    Dimmed(typography.bodySmall.withoutShadowOnDarkContent(), supportingContent)
                }
            }
            if (trailingContent != null) {
                Box(modifier = Modifier.padding(start = 8.dp)) {
                    ProvideTextStyle(typography.labelLarge.withoutShadowOnDarkContent(), trailingContent)
                }
            }
        }
    }
}

/** 一行开关，按一下切换。右边的 Switch 只显示状态，读屏念的开关状态在整行上。 */
@Composable
fun SwitchListItem(
    checked: Boolean,
    onClick: () -> Unit,
    headlineContent: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    supportingContent: (@Composable () -> Unit)? = null,
) {
    val state = stringResource(if (checked) R.string.ui_switch_on else R.string.ui_switch_off)
    ActionListItem(
        onClick = onClick,
        headlineContent = headlineContent,
        modifier = modifier.semantics {
            role = Role.Switch
            toggleableState = ToggleableState(checked)
            // 只有 toggleableState 时，电视上常见的 TalkBack 版本在切换后不念
            stateDescription = state
        },
        supportingContent = supportingContent,
        trailingContent = { Switch(checked = checked, onCheckedChange = null) },
    )
}

/** 次要的内容，比名字淡一些。 */
@Composable
private fun Dimmed(style: TextStyle? = null, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalContentColor provides LocalContentColor.current.copy(alpha = 0.8f)) {
        if (style == null) content() else ProvideTextStyle(style, content)
    }
}
