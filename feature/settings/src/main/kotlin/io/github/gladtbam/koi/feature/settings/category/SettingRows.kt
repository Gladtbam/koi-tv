package io.github.gladtbam.koi.feature.settings.category

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.model.SeekSeconds
import io.github.gladtbam.koi.core.ui.ActionListItem
import io.github.gladtbam.koi.core.ui.ChoiceSettingRow
import io.github.gladtbam.koi.core.ui.FocusMemory
import io.github.gladtbam.koi.core.ui.RestoreFocusEffect
import io.github.gladtbam.koi.core.ui.SwitchListItem
import io.github.gladtbam.koi.core.ui.announced
import io.github.gladtbam.koi.core.ui.focusMemoryContainer
import io.github.gladtbam.koi.core.ui.restorableFocus
import io.github.gladtbam.koi.core.ui.scrollToRestored
import io.github.gladtbam.koi.core.ui.spokenList
import io.github.gladtbam.koi.feature.settings.R
import io.github.gladtbam.koi.feature.settings.search.settingEntry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 一个分类的页面：标题下面是一行行设置。[focusKey] 变化时如果焦点不在页面上就再放一次焦点，比如账号读出来之后。
 * [defaultRow] 是进来时焦点所在的那一行（从 0 数起）：它可能排在屏幕外面，要先滚过去。
 * [rowPending] 是要恢复焦点的那一行还不知道有没有，先等一等再找它，最多等 [ROW_WAIT_MS]。
 * [info] 是读屏接着标题念的内容：[InfoItem] 不能获得焦点，读屏念不到。[infoPending] 表示它还没算出来，
 * 要等它才念标题（标题出现后不能变，见 [announced]）；之后变了也不再念，从下一页返回时只念标题。
 */
@Composable
internal fun SettingsPage(
    title: String,
    focusMemory: FocusMemory,
    modifier: Modifier = Modifier,
    focusKey: Any? = Unit,
    defaultRow: Int = 0,
    rowPending: Boolean = false,
    info: String? = null,
    infoPending: Boolean = false,
    content: LazyListScope.() -> Unit,
) {
    val listState = rememberLazyListState()
    val pending by rememberUpdatedState(rowPending)
    RestoreFocusEffect(focusMemory, focusKey) {
        // 从下一页返回时列表还在原来的位置，那一行已经排出来了；从搜索设置打开时要找一找
        if (focusMemory.restoreKey != null) {
            withTimeoutOrNull(ROW_WAIT_MS) { snapshotFlow { pending }.first { !it } }
            listState.scrollToRestored(focusMemory)
            return@RestoreFocusEffect
        }
        withFrameNanos { }
        // 第 0 项是标题
        if (listState.layoutInfo.visibleItemsInfo.none { it.index == defaultRow + 1 }) {
            listState.scrollToItem(defaultRow + 1)
        }
    }
    val opened = if (focusMemory.restoreKey == null) spokenList(title, info) else title
    val spoken = if (infoPending) null else remember { opened }
    Surface(modifier = modifier.fillMaxSize().announced(spoken)) {
        LazyColumn(
            modifier = Modifier.focusMemoryContainer(focusMemory),
            state = listState,
            contentPadding = PaddingValues(
                horizontal = KoiDimens.SafeAreaHorizontal,
                vertical = KoiDimens.SafeAreaVertical,
            ),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.padding(bottom = 16.dp),
                )
            }
            content()
        }
    }
}

private const val ROW_WAIT_MS = 2_000L

/** 一行设置的宽度和焦点记忆。每页第一行的 [isDefault] 是 true，进来时焦点在它上面。 */
internal fun Modifier.settingRow(focusMemory: FocusMemory, key: String, isDefault: Boolean = false): Modifier =
    restorableFocus(focusMemory, key, isDefault)

/** 一个开关。整行可以按，右边的开关只显示状态。 */
@Composable
internal fun SwitchSettingRow(
    title: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    detail: String? = null,
) {
    SwitchListItem(
        checked = checked,
        onClick = { onChange(!checked) },
        modifier = modifier,
        headlineContent = { Text(title) },
        supportingContent = detail?.let { { Text(it) } },
    )
}

/** 打开另一页，或者马上执行的一行。 */
@Composable
internal fun LinkSettingRow(title: String, detail: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    ActionListItem(
        onClick = onClick,
        modifier = modifier,
        headlineContent = { Text(title) },
        supportingContent = { Text(detail) },
    )
}

/** 标题和说明照 [settingEntry] 写的开关。 */
internal fun LazyListScope.switchRow(
    focusMemory: FocusMemory,
    row: String,
    checked: Boolean,
    isDefault: Boolean = false,
    onChange: (Boolean) -> Unit,
) = item(key = row) {
    val entry = settingEntry(row)
    SwitchSettingRow(
        title = stringResource(entry.title),
        checked = checked,
        onChange = onChange,
        modifier = Modifier.settingRow(focusMemory, row, isDefault),
        detail = entry.detail?.let { stringResource(it) },
    )
}

/** 标题和说明照 [settingEntry] 写的一行，按下去打开另一页。 */
internal fun LazyListScope.linkRow(
    focusMemory: FocusMemory,
    row: String,
    isDefault: Boolean = false,
    onClick: () -> Unit,
) = item(key = row) {
    val entry = settingEntry(row)
    LinkSettingRow(
        title = stringResource(entry.title),
        detail = stringResource(checkNotNull(entry.detail)),
        onClick = onClick,
        modifier = Modifier.settingRow(focusMemory, row, isDefault),
    )
}

/** 从几项里选一项，[text] 给出每一项的名称和说明（没有说明时是 null）。 */
@Composable
internal fun <T> OptionSettingRow(
    title: String,
    options: List<T>,
    selected: T,
    text: (T) -> Pair<Int, Int?>,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    panelDescription: String? = null,
) {
    ChoiceSettingRow(
        title = title,
        value = stringResource(text(selected).first),
        options = options,
        isSelected = { it == selected },
        label = { stringResource(text(it).first) },
        optionDetail = { option -> text(option).second?.let { stringResource(it) } },
        onSelect = onSelect,
        modifier = modifier,
        panelDescription = panelDescription,
    )
}

/** 选几秒的一行；[zeroText] 是 0 秒显示的文字。 */
@Composable
internal fun SecondsSettingRow(
    title: String,
    seconds: Int,
    onSelect: (Int) -> Unit,
    description: String,
    modifier: Modifier = Modifier,
    options: List<Int> = SeekSeconds.OPTIONS,
    zeroText: String? = null,
) {
    val text: @Composable (Int) -> String = { value ->
        zeroText?.takeIf { value == 0 } ?: stringResource(R.string.settings_seconds, value.toString())
    }
    ChoiceSettingRow(
        title = title,
        value = text(seconds),
        options = options,
        isSelected = { it == seconds },
        label = text,
        onSelect = onSelect,
        panelDescription = description,
        modifier = modifier,
    )
}

/** 只读的一项：上面说明，下面内容。不能获得焦点。 */
@Composable
internal fun InfoItem(label: String, value: String) {
    Column(modifier = Modifier.padding(vertical = 4.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(text = value, style = MaterialTheme.typography.bodyLarge)
    }
}

/** 把几个 [InfoItem] 的说明和内容连成一句，给 [SettingsPage] 的 info 用；为 null 的跳过。 */
@Composable
internal fun spokenInfo(vararg items: Pair<String, String>?): String =
    spokenList(*items.map { item -> item?.let { "${it.first} ${it.second}" } }.toTypedArray())
