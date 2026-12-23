package io.github.gladtbam.koi.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import io.github.gladtbam.koi.core.designsystem.HideSystemBarsInDialog
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens

/** 各种提示共用的对话框，[spoken] 是读屏在打开时念的标题和要点：不能点外面关掉，打开时焦点放在 [content] 用了 initialFocus 的按钮上。 */
@Composable
fun PromptDialog(
    spoken: String,
    onDismiss: () -> Unit,
    maxWidth: Dp = 640.dp,
    content: @Composable (initialFocus: FocusRequester) -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(dismissOnClickOutside = false, usePlatformDefaultWidth = false),
    ) {
        HideSystemBarsInDialog()
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            withFrameNanos { }
            focus.tryRequestFocus()
        }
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
