package io.github.gladtbam.koi.core.designsystem

import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.InputMethodManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/**
 * 把手机上按的方向键、打的字送到正在接收按键的窗口，弹窗也算。只在主线程上用。
 *
 * 按键走系统给输入法用的接口，之后和遥控器的按键一样处理：童锁照样拦，改过的按键照样生效。
 */
object RemoteInput {

    private val windows = mutableListOf<RemoteWindow>()
    private val refusing = mutableListOf<View>()

    /** 正在接收按键的是页面，不是弹窗。 */
    val isOnPage: Boolean get() = focusedWindow()?.let { it.view.parent !is DialogWindowProvider } == true

    /** 现在这一步只能用电视的遥控器操作，见 [RefuseRemoteInput]。 */
    val isRefused: Boolean
        get() {
            val activity = focusedWindow()?.view?.findActivity() ?: return false
            return refusing.any { it.findActivity() === activity }
        }

    /** 按一下 [keyCode]，[long] 时按住。没有窗口在接收按键（系统的界面盖着）、不接收手机按键时返回 false。 */
    fun press(keyCode: Int, long: Boolean = false): Boolean {
        val window = focusedWindow()?.takeUnless { isRefused } ?: return false
        window.stayAwake()
        val view = window.view
        // 按返回键时先收起键盘：按键没有经过输入法，它不会自己收起
        if (keyCode == KeyEvent.KEYCODE_BACK && view.hideKeyboard()) return true
        val inputMethods = view.context.getSystemService(InputMethodManager::class.java)
        val downTime = SystemClock.uptimeMillis()
        fun send(action: Int, repeat: Int = 0, flags: Int = 0) = inputMethods.dispatchKeyEventFromInputMethod(
            view,
            KeyEvent(
                downTime, SystemClock.uptimeMillis(), action, keyCode, repeat, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0,
                flags, InputDevice.SOURCE_DPAD,
            ),
        )
        send(KeyEvent.ACTION_DOWN)
        if (long) send(KeyEvent.ACTION_DOWN, repeat = 1, flags = KeyEvent.FLAG_LONG_PRESS)
        send(KeyEvent.ACTION_UP)
        return true
    }

    /** 把有焦点的输入框里的文字换成 [text]；焦点不在输入框上时，页面上只有一个输入框就填它。没有能填的返回 false。 */
    fun enterText(text: String): Boolean {
        val window = focusedWindow()?.takeUnless { isRefused } ?: return false
        val fields = (window.view as? RootForTest)?.semanticsOwner?.unmergedRootSemanticsNode?.textFields().orEmpty()
        val field = fields.firstOrNull {
            it.config.getOrNull(SemanticsProperties.Focused) == true
        } ?: fields.singleOrNull() ?: return false
        window.stayAwake()
        return field.config.getOrNull(SemanticsActions.SetText)?.action?.invoke(AnnotatedString(text)) == true
    }

    internal fun add(window: RemoteWindow) {
        windows += window
    }

    internal fun remove(window: RemoteWindow) {
        windows -= window
        window.release()
    }

    internal fun refuse(view: View) {
        refusing += view
    }

    internal fun acceptAgain(view: View) {
        refusing -= view
    }

    private fun focusedWindow(): RemoteWindow? = windows.lastOrNull { it.view.hasWindowFocus() }

    private fun View.hideKeyboard(): Boolean {
        if (ViewCompat.getRootWindowInsets(this)?.isVisible(WindowInsetsCompat.Type.ime()) != true) return false
        return context.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(windowToken, 0)
    }

    private fun SemanticsNode.textFields(): List<SemanticsNode> = children.flatMap {
        it.textFields()
    } + listOfNotNull(takeIf { SemanticsActions.SetText in config && layoutInfo.isPlaced })
}

/** 一个能接收手机上按的键的窗口。 */
internal class RemoteWindow(val view: View) {
    private val letSleep = Runnable { view.rootView.keepScreenOn = false }

    /** 手机上按过键以后过一阵才进屏保：系统不知道有人在操作，屏保一开 Koi 就退到后台，手机也控制不了了。 */
    fun stayAwake() {
        view.rootView.keepScreenOn = true
        view.removeCallbacks(letSleep)
        view.postDelayed(letSleep, AWAKE_MS)
    }

    fun release() {
        view.removeCallbacks(letSleep)
    }

    private companion object {
        const val AWAKE_MS = 5 * 60_000L
    }
}

/** 让这个窗口接收手机上按的键。[PointerRoot] 里已经有了。 */
@Composable
fun ReceiveRemoteInput() {
    val view = LocalView.current
    DisposableEffect(view) {
        val window = RemoteWindow(view)
        RemoteInput.add(window)
        onDispose { RemoteInput.remove(window) }
    }
}

/**
 * 显示着的时候，这个页面和它的弹窗都不接收手机上按的键、打的字，只能用电视的遥控器操作。
 *
 * 用在关系到账号和令牌、做了不能恢复的地方：批准登录、登录、改服务器地址和请求标头、信任证书、输入 PIN、删除影片。
 * 手机上的按键是服务器转来的，拿到这个账号的人不在电视前也能发。
 */
@Composable
fun RefuseRemoteInput() {
    val view = LocalView.current
    DisposableEffect(view) {
        RemoteInput.refuse(view)
        onDispose { RemoteInput.acceptAgain(view) }
    }
}
