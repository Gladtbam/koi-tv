package io.github.gladtbam.koi.feature.detail

import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.tv.material3.AssistChip
import androidx.tv.material3.AssistChipDefaults
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.FilterChip
import androidx.tv.material3.FilterChipDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.OutlinedButtonDefaults
import androidx.tv.material3.SuggestionChip
import androidx.tv.material3.SuggestionChipDefaults

/*
 * 详情页的按钮和标签。TV Material 的按钮获得焦点时用正文的颜色作底色，不跟着海报的颜色变（见 TintedTheme），
 * 这里改用和列表项一样的那一种。没有取到颜色时两种是一样的。
 */

@Composable
internal fun DetailButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Button(
        onClick = onClick,
        modifier = modifier,
        colors = ButtonDefaults.colors(
            focusedContainerColor = colors.inverseSurface,
            focusedContentColor = colors.inverseOnSurface,
        ),
        content = content,
    )
}

@Composable
internal fun DetailOutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    OutlinedButton(
        onClick = onClick,
        modifier = modifier,
        colors = OutlinedButtonDefaults.colors(
            focusedContainerColor = colors.inverseSurface,
            focusedContentColor = colors.inverseOnSurface,
        ),
        content = content,
    )
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun DetailFilterChip(
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    FilterChip(
        selected = selected,
        onClick = onClick,
        modifier = modifier,
        colors = FilterChipDefaults.colors(
            focusedContainerColor = colors.inverseSurface,
            focusedContentColor = colors.inverseOnSurface,
            focusedSelectedContainerColor = colors.inverseSurface,
            focusedSelectedContentColor = colors.inverseOnSurface,
        ),
        content = content,
    )
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun DetailAssistChip(onClick: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    AssistChip(
        onClick = onClick,
        modifier = modifier,
        colors = AssistChipDefaults.colors(
            focusedContainerColor = colors.inverseSurface,
            focusedContentColor = colors.inverseOnSurface,
        ),
        content = content,
    )
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun DetailSuggestionChip(onClick: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    SuggestionChip(
        onClick = onClick,
        modifier = modifier,
        colors = SuggestionChipDefaults.colors(
            focusedContainerColor = colors.inverseSurface,
            focusedContentColor = colors.inverseOnSurface,
        ),
        content = content,
    )
}
