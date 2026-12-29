package io.github.gladtbam.koi.core.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens

/**
 * 从右侧弹出的多选面板，外观和 [ChoicePanel] 一样，每项是一个开关：按一下选上或去掉，面板不收起。
 * 返回键收起，焦点回到打开它的那一行。
 */
@Composable
fun <T> MultiChoicePanel(
    title: String,
    options: List<T>,
    isSelected: (T) -> Boolean,
    label: @Composable (T) -> String,
    onSelect: (option: T, selected: Boolean) -> Unit,
    onDismiss: () -> Unit,
    description: String? = null,
) {
    SidePanelDialog(title = title, onDismiss = onDismiss) {
        val firstFocus = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            withFrameNanos { }
            firstFocus.tryRequestFocus()
        }
        Column(
            modifier = Modifier
                .ignoreEarlierConfirm()
                .fillMaxSize()
                .padding(start = 16.dp, end = 16.dp, top = KoiDimens.SafeAreaVertical),
        ) {
            SidePanelHeader(title, description)
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(bottom = KoiDimens.SafeAreaVertical),
            ) {
                itemsIndexed(options) { index, option ->
                    val selected = isSelected(option)
                    SwitchListItem(
                        checked = selected,
                        onClick = { onSelect(option, !selected) },
                        headlineContent = { Text(label(option), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        modifier = if (index == 0) Modifier.focusRequester(firstFocus) else Modifier,
                    )
                }
            }
        }
    }
}
