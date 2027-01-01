package io.github.gladtbam.koi.feature.settings.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import io.github.gladtbam.koi.feature.settings.R

@Composable
internal fun rowName(row: HomeRowItem): String = when (row.kind) {
    HomeRowKind.CONTINUE_WATCHING -> stringResource(R.string.home_layout_row_continue_watching)
    HomeRowKind.NEXT_UP -> stringResource(R.string.home_layout_row_next_up)
    HomeRowKind.FAVORITES -> stringResource(R.string.home_layout_row_favorites)
    HomeRowKind.SUGGESTIONS -> stringResource(R.string.home_layout_row_suggestions)
    HomeRowKind.LATEST -> stringResource(R.string.home_layout_row_latest, row.name.orEmpty())
    HomeRowKind.CUSTOM -> row.name.orEmpty()
}
