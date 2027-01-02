package io.github.gladtbam.koi.feature.settings.home

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import io.github.gladtbam.koi.core.ui.ChoiceSettingRow
import io.github.gladtbam.koi.feature.settings.R

/** “接下来”里不列多久没看的剧。 */
@Composable
internal fun NextUpMonthsRow(months: Int, onChange: (Int) -> Unit, modifier: Modifier = Modifier) = ChoiceSettingRow(
    title = stringResource(R.string.home_layout_stale),
    detail = stringResource(R.string.home_layout_stale_detail),
    value = monthsText(months),
    options = NEXT_UP_MONTHS,
    isSelected = { it == months },
    label = { monthsText(it) },
    onSelect = onChange,
    modifier = modifier,
)

@Composable
private fun monthsText(months: Int): String = if (months <= 0) {
    stringResource(R.string.home_layout_stale_never)
} else {
    pluralStringResource(R.plurals.home_layout_stale_months, months, months)
}

private val NEXT_UP_MONTHS = listOf(0, 1, 3, 6)
