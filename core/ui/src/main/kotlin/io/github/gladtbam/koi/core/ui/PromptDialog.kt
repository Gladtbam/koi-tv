package io.github.gladtbam.koi.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Button
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.KoiDialog
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens

/** 各种提示共用的对话框，[spoken] 是读屏在打开时念的标题和要点：不能点外面关掉，打开时焦点放在 [content] 用了 initialFocus 的按钮上。 */
@Composable
fun PromptDialog(
    spoken: String,
    onDismiss: () -> Unit,
    maxWidth: Dp = 640.dp,
    content: @Composable (initialFocus: FocusRequester) -> Unit,
) {
    KoiDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(dismissOnClickOutside = false, usePlatformDefaultWidth = false),
    ) {
        val focus = rememberInitialFocus()
        // 对话框不在 Surface 里，文字颜色要自己给
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
            Column(
                modifier = Modifier
                    .padding(horizontal = KoiDimens.SafeAreaHorizontal, vertical = 16.dp)
                    .widthIn(max = maxWidth)
                    // 有的提示是自己弹出来的，那时可能正按着确认键
                    .ignoreEarlierConfirm()
                    .announced(spoken)
                    .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(16.dp))
                    // 界面调大后可能比屏幕高，移动焦点时跟着滚动
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 40.dp, vertical = 32.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                content(focus)
            }
        }
    }
}

/**
 * 标题、说明和一两个按钮。[first]、[second] 是按钮的文字和动作，焦点先在 [first] 上；都没有时只是等着。
 * [spokenBody] 是读屏念的说明，和 [body] 写法不同时才填。
 */
@Composable
fun MessagePrompt(
    title: String,
    body: String?,
    onDismiss: () -> Unit,
    first: Pair<Int, () -> Unit>? = null,
    second: Pair<Int, () -> Unit>? = null,
    spokenBody: String? = body,
    maxWidth: Dp = 640.dp,
) {
    PromptDialog(spoken = spokenList(title, spokenBody), onDismiss = onDismiss, maxWidth = maxWidth) { initialFocus ->
        Text(text = title, style = MaterialTheme.typography.titleLarge)
        if (body != null) {
            Text(
                text = body,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (first == null) return@PromptDialog
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = first.second, modifier = Modifier.focusRequester(initialFocus)) {
                Text(stringResource(first.first))
            }
            second?.let { (text, onClick) -> OutlinedButton(onClick = onClick) { Text(stringResource(text)) } }
        }
    }
}
