package io.github.gladtbam.koi.feature.player

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.ui.TrackListItem
import io.github.gladtbam.koi.core.ui.tryRequestFocus

/**
 * 右侧的单选面板：标题下面一行一个选项，最后可以有一段说明 [note]。打开时焦点在选中的一项上，
 * 选了马上生效，面板不收起，返回键收起。
 */
@Composable
internal fun <T : Enum<T>> SingleChoicePanel(
    title: String,
    options: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    headline: @Composable (T) -> String,
    modifier: Modifier = Modifier,
    supporting: @Composable (T) -> String? = { null },
    isEnabled: (T) -> Boolean = { true },
    note: String? = null,
) = SingleChoicePanel(title, options, selected, { it.name }, onSelect, headline, modifier, supporting, isEnabled, note)

/** 同上，[optionKey] 在这些选项里要唯一。 */
@Composable
internal fun <T : Any> SingleChoicePanel(
    title: String,
    options: List<T>,
    selected: T,
    optionKey: (T) -> Any,
    onSelect: (T) -> Unit,
    headline: @Composable (T) -> String,
    modifier: Modifier = Modifier,
    supporting: @Composable (T) -> String? = { null },
    isEnabled: (T) -> Boolean = { true },
    note: String? = null,
) {
    val selectedFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        selectedFocus.tryRequestFocus()
    }
    PanelColumn(modifier) {
        item(key = "title") { SectionTitle(title) }
        items(options, key = optionKey) { option ->
            TrackListItem(
                headline = headline(option),
                supporting = supporting(option),
                selected = option == selected,
                onClick = { onSelect(option) },
                enabled = isEnabled(option),
                modifier = if (option == selected) Modifier.focusRequester(selectedFocus) else Modifier,
            )
        }
        if (note != null) {
            item(key = "note") {
                Text(
                    text = note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                )
            }
        }
    }
}
