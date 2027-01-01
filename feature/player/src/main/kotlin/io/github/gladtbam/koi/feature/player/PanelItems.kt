package io.github.gladtbam.koi.feature.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.LocalTextStyle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.pointerTap
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.designsystem.theme.withoutShadowOnDarkContent
import io.github.gladtbam.koi.core.ui.ActionListItem
import io.github.gladtbam.koi.core.ui.SwitchListItem
import io.github.gladtbam.koi.core.ui.TrackListItem
import io.github.gladtbam.koi.core.ui.TrackText
import io.github.gladtbam.koi.core.ui.joinWithDot
import io.github.gladtbam.koi.core.ui.notSpoken
import io.github.gladtbam.koi.core.ui.spokenState
import io.github.gladtbam.koi.core.ui.tryRequestFocus
import java.util.Locale
import kotlin.math.absoluteValue

/** 一打开就滚到选中的第 [selectedItem] 行上面几行：选项多时它可能在屏幕外，没排版出来就拿不到焦点。 */
@Composable
internal fun rememberPanelListState(selectedItem: Int): LazyListState =
    rememberLazyListState(initialFirstVisibleItemIndex = (selectedItem - 3).coerceAtLeast(0))

/** 打开面板时焦点放在当前选中的一项；没有选中的时放在第一项。 */
@Composable
internal fun FocusOnOpen(selectedFocus: FocusRequester, firstFocus: FocusRequester? = null) {
    LaunchedEffect(Unit) {
        withFrameNanos { }
        if (!selectedFocus.tryRequestFocus()) firstFocus?.tryRequestFocus()
    }
}

/** 列表里的一条音轨或字幕。 */
@Composable
internal fun OptionItem(
    text: TrackText,
    available: Boolean,
    unavailableLabel: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** 能选，但有额外说明，比如要请服务器转码。 */
    noteLabel: String? = null,
) {
    TrackListItem(
        headline = text.headline,
        supporting = joinWithDot(listOfNotNull(text.supporting, if (available) noteLabel else unavailableLabel))
            .ifEmpty { null },
        selected = selected,
        onClick = onClick,
        enabled = available,
        modifier = modifier,
    )
}

/**
 * 用左右键调的一行，[value] 显示在右边，确认键恢复默认。[onAdjust] 的第二个参数是按住不放时系统重复了几次；
 * 为 null 时左右键没有用。用鼠标或手指点值的左边、右边也一样。
 */
@Composable
internal fun AdjustItem(
    title: String,
    hint: String,
    value: String,
    onAdjust: ((direction: Int, repeats: Int) -> Unit)?,
    onReset: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ActionListItem(
        onClick = onReset,
        headlineContent = { Text(title, style = LocalTextStyle.current.withoutShadowOnDarkContent()) },
        supportingContent = { Text(hint, style = LocalTextStyle.current.withoutShadowOnDarkContent()) },
        trailingContent = {
            val style = MaterialTheme.typography.titleMedium.withoutShadowOnDarkContent()
            Box {
                // 箭头和值读屏都不念：读屏的人用左右键，值在上面的状态里
                Text(
                    text = if (onAdjust == null) value else "‹ $value ›",
                    // 蓝牙设备的名字可能很长，不能把左边的标题挤没了
                    modifier = Modifier.widthIn(max = ValueMaxWidth).notSpoken(),
                    style = style,
                    maxLines = 1,
                    overflow = TextOverflow.MiddleEllipsis,
                )
                if (onAdjust != null) {
                    // 点左半边减、右半边加，比只点箭头容易点中
                    Row(modifier = Modifier.matchParentSize()) {
                        Box(modifier = Modifier.weight(1f).fillMaxHeight().pointerTap { onAdjust(-1, 0) })
                        Box(modifier = Modifier.weight(1f).fillMaxHeight().pointerTap { onAdjust(1, 0) })
                    }
                }
            }
        },
        modifier = modifier.spokenState(value).onPreviewKeyEvent { event ->
            val direction = when (event.key) {
                Key.DirectionLeft -> -1
                Key.DirectionRight -> 1
                else -> return@onPreviewKeyEvent false
            }
            if (event.type == KeyEventType.KeyDown) onAdjust?.invoke(direction, event.nativeKeyEvent.repeatCount)
            // 左右键都留在这一行，不让焦点移走
            true
        },
    )
}

/** 面板里的开关，按确认键切换，改了马上生效，也记进设置。 */
@Composable
internal fun PanelSwitchItem(checked: Boolean, title: String, hint: String, onChange: (Boolean) -> Unit) {
    SwitchListItem(
        checked = checked,
        onClick = { onChange(!checked) },
        headlineContent = { Text(title, style = LocalTextStyle.current.withoutShadowOnDarkContent()) },
        supportingContent = { Text(hint, style = LocalTextStyle.current.withoutShadowOnDarkContent()) },
    )
}

/** 面板最下面的一段说明。 */
internal fun LazyListScope.noteItem(text: Int) = item(key = "note") { PanelNote(stringResource(text)) }

@Composable
internal fun PanelNote(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
    )
}

@Composable
internal fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        color = KoiTheme.colors.playerTextSecondary,
        modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 8.dp),
    )
}

/** 换算成秒，按 [format] 保留小数，带正负号。 */
internal fun formatDelay(delayMillis: Long, format: String): String {
    val seconds = String.format(Locale.ROOT, format, delayMillis.absoluteValue / 1000.0)
    val sign = when {
        delayMillis > 0 -> "+"
        delayMillis < 0 -> "-"
        else -> ""
    }
    return "$sign$seconds"
}

private val ValueMaxWidth = 200.dp
