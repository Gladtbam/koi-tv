package io.github.gladtbam.koi.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens

/**
 * 标题和说明固定在上面、下面是列表的页面：列表滚动时说明也看得到。[listModifier] 加在列表上。
 * [result] 是刚才做的一步成没成，只给读屏念：删除上面的一行时，写着结果的那一行可能在屏幕外，所以不放在列表里。
 */
@Composable
fun SettingsListPage(
    title: String,
    intro: String,
    focusMemory: FocusMemory,
    modifier: Modifier = Modifier,
    listModifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
    result: @Composable () -> Unit = {},
    content: LazyListScope.() -> Unit,
) {
    Surface(modifier = modifier.fillMaxSize().announced(title)) {
        Column(
            modifier = Modifier.padding(
                start = KoiDimens.SafeAreaHorizontal,
                end = KoiDimens.SafeAreaHorizontal,
                top = KoiDimens.SafeAreaVertical,
            ),
        ) {
            Text(text = title, style = MaterialTheme.typography.headlineMedium)
            result()
            Paragraph(intro)
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxHeight()
                    .focusMemoryContainer(focusMemory)
                    .then(listModifier),
                contentPadding = PaddingValues(top = 8.dp, bottom = KoiDimens.SafeAreaVertical),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                content = content,
            )
        }
    }
}

/** 一段说明文字。 */
@Composable
fun Paragraph(text: String) {
    Text(
        text = text,
        modifier = Modifier.padding(vertical = 4.dp),
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
