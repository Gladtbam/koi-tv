package io.github.gladtbam.koi.feature.library

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import io.github.gladtbam.koi.core.ui.ChoiceSettingRow

@Composable
internal fun <T> FilterRow(
    title: String,
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    ChoiceSettingRow(
        title = title,
        value = label(selected),
        options = options,
        isSelected = { it == selected },
        label = label,
        onSelect = onSelect,
        modifier = modifier,
    )
}

/** 可以选几个的条件：第一项是“全部”，选了它就都不选；选一个面板不收起，接着选别的。 */
@Composable
internal fun AnyOfRow(
    @StringRes title: Int,
    options: List<String>,
    selected: Set<String>,
    label: (String) -> String?,
    onChange: ((Set<String>) -> Set<String>) -> Unit,
) {
    val all = stringResource(R.string.library_filter_all)
    ChoiceSettingRow(
        title = stringResource(title),
        value = if (selected.isEmpty()) {
            all
        } else {
            chosenNames(selected, label) ?: pluralStringResource(
                R.plurals.library_filter_chosen,
                selected.size,
                selected.size,
            )
        },
        options = listOf(null) + options,
        isSelected = { if (it == null) selected.isEmpty() else it in selected },
        label = { it?.let(label) ?: all },
        onSelect = { id ->
            onChange { chosen ->
                if (id == null) {
                    emptySet()
                } else if (id in chosen) {
                    chosen - id
                } else {
                    chosen + id
                }
            }
        },
        panelDescription = stringResource(R.string.library_filter_any_of),
        closeOnSelect = false,
        multiple = true,
    )
}

/** 选了一两个时写出名字，比如“悬疑/推理”；再多就写有几个，比如“类型（3）”。[title] 是这个条件的名字。 */
@Composable
internal fun anyOfLabel(@StringRes title: Int, selected: Set<String>, label: (String) -> String?): String =
    chosenNames(selected, label) ?: stringResource(
        R.string.library_filter_several,
        stringResource(title),
        selected.size,
    )

/** 选得多、写不下，或者还没读到名字时为 null。 */
private fun chosenNames(selected: Set<String>, label: (String) -> String?): String? =
    selected.mapNotNull(label).takeIf { it.size == selected.size && it.size <= MAX_NAMES }?.joinToString("/")

private const val MAX_NAMES = 2
