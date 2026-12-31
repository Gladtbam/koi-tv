package io.github.gladtbam.koi.ui

import android.view.KeyEvent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * 长按返回键。主页面收到按键时先交给它（[onKey]）；没有设 [action] 时不管，松开时照常返回一页。
 * 弹窗和面板是另外的窗口，在那里按住返回键不经过这里，松开时照常关掉。
 */
class LongBack {
    internal var action: (() -> Unit)? = null

    /** 这一次按住已经处理过了，松开之前的按键都不再往下传。 */
    private var handled = false

    /** 返回 true 时这一次按键不再往下传。 */
    fun onKey(keyCode: Int, down: Boolean, repeatCount: Int): Boolean {
        if (keyCode != KeyEvent.KEYCODE_BACK) return false
        if (down && repeatCount == 0) handled = false
        val action = action
        if (down && repeatCount > 0 && !handled && action != null) {
            handled = true
            action()
        }
        return handled.also { if (!down) handled = false }
    }
}

val LocalLongBack = staticCompositionLocalOf { LongBack() }

/** [enabled] 时按住返回键调用 [onLongBack]。 */
@Composable
internal fun LongBackEffect(enabled: Boolean, onLongBack: () -> Unit) {
    val longBack = LocalLongBack.current
    val current by rememberUpdatedState(onLongBack)
    DisposableEffect(longBack, enabled) {
        if (enabled) longBack.action = { current() }
        onDispose { longBack.action = null }
    }
}
