package io.github.gladtbam.koi.core.ui

import android.view.KeyEvent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * 长按返回键。主页面收到按键时先交给它（[onKey]）；没有设 [action] 时不管，松开时照常返回一页。
 * 弹窗和右侧面板是另外的窗口，在那里按住返回键不经过这里，松开时照常关掉；画在页面里的面板用 [SuspendLongBack]。
 */
class LongBack {
    internal var action: (() -> Unit)? = null

    /** 页面里开着几个面板：松开时先关掉它们，不回首页。 */
    internal var suspended = 0

    /** 按下时就在这里收到的。别的窗口在按下时关掉的话，后面重复的按键会到这里，不能算。 */
    private var pressed = false

    /** 这一次按住已经处理过了，松开之前的按键都不再往下传。 */
    private var handled = false

    /** 返回 true 时这一次按键不再往下传。 */
    fun onKey(keyCode: Int, down: Boolean, repeatCount: Int): Boolean {
        if (keyCode != KeyEvent.KEYCODE_BACK) return false
        if (down && repeatCount == 0) {
            pressed = true
            handled = false
        }
        val action = action.takeIf { suspended == 0 }
        if (down && repeatCount > 0 && pressed && !handled && action != null) {
            handled = true
            action()
        }
        return handled.also {
            if (!down) {
                pressed = false
                handled = false
            }
        }
    }
}

val LocalLongBack = staticCompositionLocalOf { LongBack() }

/** [enabled] 时按住返回键调用 [onLongBack]。 */
@Composable
fun LongBackEffect(enabled: Boolean, onLongBack: () -> Unit) {
    val longBack = LocalLongBack.current
    val current by rememberUpdatedState(onLongBack)
    DisposableEffect(longBack, enabled) {
        if (enabled) longBack.action = { current() }
        onDispose { longBack.action = null }
    }
}

/** 画在页面里的面板开着时用：按住返回键和按一下一样，先关掉面板。 */
@Composable
fun SuspendLongBack() {
    val longBack = LocalLongBack.current
    DisposableEffect(longBack) {
        longBack.suspended++
        onDispose { longBack.suspended-- }
    }
}
