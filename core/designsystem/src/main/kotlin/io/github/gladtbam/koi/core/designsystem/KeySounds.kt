package io.github.gladtbam.koi.core.designsystem

import android.graphics.Rect
import android.os.Build
import android.view.KeyEvent
import android.view.SoundEffectConstants
import android.view.View
import android.view.ViewConfiguration
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * 用遥控器移动焦点、按确认键时的轻响。
 *
 * Compose 自己也会响，但播放视频时照样响，电视上的按钮按下时又不响，所以不用它的（[PointerRoot] 里关掉了）。
 */
fun interface KeySounds {
    /** [effect] 是 [SoundEffectConstants] 里的。 */
    fun play(view: View, effect: Int)

    companion object {
        /** 用电视系统的声音和音量；系统里关掉了按键音就不响。 */
        val System = KeySounds { view, effect -> view.rootView.playSoundEffect(effect) }
    }
}

/** 为 null 时不响。播放视频的页面不给：不能混进影片的声音里。要放在 [PointerRoot] 外面。 */
val LocalKeySounds = staticCompositionLocalOf<KeySounds?> { null }

/** 看着窗口收到的每个按键，该响的时候响。 */
internal class KeySoundPlayer(private val view: View, private val sounds: KeySounds) {
    private val before = Rect()
    private val after = Rect()

    fun around(event: KeyEvent, dispatch: (KeyEvent) -> Boolean): Boolean {
        val direction = DIRECTIONS[event.keyCode]
        if (direction == null || event.action != KeyEvent.ACTION_DOWN) {
            // 页面用掉以后可能会回收
            val confirmed = event.isShortConfirm
            return dispatch(event).also { if (it && confirmed) sounds.play(view, SoundEffectConstants.CLICK) }
        }
        val repeated = event.repeatCount > 0
        view.getFocusedRect(before)
        val handled = dispatch(event)
        view.getFocusedRect(after)
        // 一排的最右边再按右回到最左边时，要先滚动，焦点过一会儿才动，所以页面用掉了的也响。
        // 按住不放时只看焦点动没动：来不及滚动的几次页面直接丢掉了
        if (before != after || (handled && !repeated)) sounds.play(view, effectOf(direction, repeated))
        return handled
    }

    private val KeyEvent.isShortConfirm: Boolean
        get() = action == KeyEvent.ACTION_UP && keyCode in CONFIRM && !isCanceled &&
            eventTime - downTime < ViewConfiguration.getLongPressTimeout()

    private fun effectOf(direction: Int, repeated: Boolean): Int = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        SoundEffectConstants.getConstantForFocusDirection(direction, repeated)
    } else {
        SoundEffectConstants.getContantForFocusDirection(direction)
    }

    private companion object {
        val DIRECTIONS = mapOf(
            KeyEvent.KEYCODE_DPAD_UP to View.FOCUS_UP,
            KeyEvent.KEYCODE_DPAD_DOWN to View.FOCUS_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT to View.FOCUS_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT to View.FOCUS_RIGHT,
        )
        val CONFIRM = setOf(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER)
    }
}
