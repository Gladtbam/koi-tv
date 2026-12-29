package io.github.gladtbam.koi.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens

/**
 * 带标题的一行卡片。离开这一行再回来时，焦点回到上次停留的卡片，见 [FocusRestoringRow]。
 * [startPadding] 是左边留的空，左边还有别的东西时可以小一些。
 */
@Composable
fun CardRow(
    title: String,
    modifier: Modifier = Modifier,
    startPadding: Dp = KoiDimens.SafeAreaHorizontal,
    state: LazyListState = rememberLazyListState(),
    content: LazyListScope.() -> Unit,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = title,
            modifier = Modifier.padding(start = startPadding, end = KoiDimens.SafeAreaHorizontal),
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        FocusRestoringRow(
            contentPadding = PaddingValues(
                start = startPadding,
                end = KoiDimens.SafeAreaHorizontal,
                top = 8.dp,
                bottom = 8.dp,
            ),
            state = state,
            content = content,
        )
    }
}
