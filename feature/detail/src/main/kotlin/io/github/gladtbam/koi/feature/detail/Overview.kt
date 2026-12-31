package io.github.gladtbam.koi.feature.detail

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.ui.LocalInterfaceEffects
import io.github.gladtbam.koi.core.ui.ScrollingPanel
import io.github.gladtbam.koi.core.ui.SidePanelDialog

/** 完整简介里的一段，[title] 为 null 时不写小标题。 */
internal data class OverviewPart(val title: String?, val text: String)

/**
 * 详情页和人物页上的简介，最多 [maxLines] 行。放不下时可以移上去，按下从右侧看完整的 [parts]；
 * 只有一段、又放得下时就是普通的文字，焦点不经过它。
 */
@Composable
internal fun Overview(
    text: String,
    /** 右侧面板的标题，写是谁的简介。 */
    title: String,
    parts: List<OverviewPart>,
    maxLines: Int,
    modifier: Modifier = Modifier,
    minLines: Int = 1,
) {
    var truncated by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    var open by remember { mutableStateOf(false) }
    // 简洁界面只留播放和选集
    val opens = (truncated || parts.size > 1) && !LocalInterfaceEffects.current.simple
    val highlighted = opens && focused
    Text(
        text = text,
        modifier = if (opens) {
            modifier
                .onFocusChanged { focused = it.isFocused }
                .frame(if (highlighted) MaterialTheme.colorScheme.inverseSurface else Color.Transparent)
                .clickable(
                    interactionSource = null,
                    indication = null,
                    onClickLabel = stringResource(R.string.detail_overview_open),
                ) { open = true }
        } else {
            Modifier
        },
        style = MaterialTheme.typography.bodyMedium,
        color = if (highlighted) MaterialTheme.colorScheme.inverseOnSurface else Color.Unspecified,
        minLines = minLines,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        onTextLayout = { truncated = it.hasVisualOverflow },
    )
    if (open) OverviewPanel(title, parts, onDismiss = { open = false })
}

/** 焦点在上面时的底色，画在文字外面一圈：不占地方，焦点来去时文字不动。 */
private fun Modifier.frame(color: Color) = drawBehind {
    val x = 12.dp.toPx()
    val y = 6.dp.toPx()
    drawRoundRect(color, Offset(-x, -y), Size(size.width + 2 * x, size.height + 2 * y), CornerRadius(8.dp.toPx()))
}

@Composable
private fun OverviewPanel(title: String, parts: List<OverviewPart>, onDismiss: () -> Unit) {
    ReadingPanel(title, onDismiss) {
        for (part in parts) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                part.title?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(part.text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}

/** 从右侧打开、只看不选的面板，长的用上下键翻。 */
@Composable
internal fun ReadingPanel(title: String, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    SidePanelDialog(title = title, onDismiss = onDismiss) {
        Column(modifier = Modifier.fillMaxSize().padding(top = KoiDimens.SafeAreaVertical, start = 8.dp, end = 8.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 8.dp),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            ScrollingPanel(modifier = Modifier.weight(1f), background = Color.Transparent) {
                Column(
                    modifier = Modifier.padding(bottom = KoiDimens.SafeAreaVertical),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) { content() }
            }
        }
    }
}
