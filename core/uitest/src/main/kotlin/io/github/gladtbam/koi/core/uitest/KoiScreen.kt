package io.github.gladtbam.koi.core.uitest

import android.app.Instrumentation
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ViewConfiguration
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.platform.app.InstrumentationRegistry
import io.github.gladtbam.koi.core.designsystem.PointerRoot
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.designsystem.theme.KoiThemeStyle
import org.junit.rules.TestRule

/**
 * 界面测试里的一页：内容放在 Koi 的主题和 [PointerRoot] 里。
 *
 * 按键、点击都从系统那里送，和真的遥控器、手指、鼠标走同一条路，弹窗也收得到。
 * 不用测试库自己的 performClick、performKeyInput：它们直接交给控件，漏掉了窗口那一层的处理。
 */
class KoiScreen private constructor(
    val compose: AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity>,
) : TestRule by compose {

    constructor() : this(createAndroidComposeRule<ComponentActivity>())

    private val instrumentation: Instrumentation = InstrumentationRegistry.getInstrumentation()

    /** 正在用的主题，显示着的时候也可以换：同步设置、到点切换时就是这样。 */
    var theme by mutableStateOf(KoiThemeStyle.BLUE)

    fun show(content: @Composable () -> Unit) {
        // 上一个测试点过屏幕时系统还在触摸模式，那时按方向键的第一下只用来退出它
        instrumentation.setInTouchMode(false)
        compose.setContent { KoiTheme(theme) { PointerRoot { content() } } }
        awaitWindow()
    }

    /** 等有窗口能收到按键，页面或者弹窗都行：刚打开、刚关掉弹窗时要过一会儿。 */
    fun awaitWindow() {
        compose.waitUntil(TIMEOUT_MS) {
            compose.onAllNodes(isRoot()).fetchSemanticsNodes().any {
                (it.root as? ViewRootForTest)?.view?.hasWindowFocus() == true
            }
        }
        compose.waitForIdle()
    }

    /** 按遥控器上的键，[keyCodes] 依次按。 */
    fun press(vararg keyCodes: Int) = keyCodes.forEach { sendKey(it, repeats = 0) }

    /** 按住遥控器上的 [keyCode]，收到两次重复才松开，算长按。 */
    fun hold(keyCode: Int) = sendKey(keyCode, repeats = 2)

    private fun sendKey(keyCode: Int, repeats: Int) {
        val downTime = SystemClock.uptimeMillis()
        fun send(action: Int, repeat: Int = 0) = inject(
            KeyEvent(
                downTime, SystemClock.uptimeMillis(), action, keyCode, repeat, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0,
                0, InputDevice.SOURCE_DPAD,
            ),
        )
        for (repeat in 0..repeats) send(KeyEvent.ACTION_DOWN, repeat)
        send(KeyEvent.ACTION_UP)
        compose.waitForIdle()
    }

    /** 点 [node] 的正中间；[x]、[y] 是在它里面的位置，0 到 1。 */
    fun tap(node: SemanticsNodeInteraction, x: Float = 0.5f, y: Float = 0.5f, pointer: Pointer = Pointer.FINGER) =
        gesture(listOf(node.at(x, y)), pointer)

    fun tap(text: String, pointer: Pointer = Pointer.FINGER) = tap(node(text), pointer = pointer)

    /** 按住 [text]，够长按的时间才松开。 */
    fun longPress(text: String) = gesture(listOf(node(text).at(0.5f, 0.5f)), Pointer.FINGER) {
        compose.mainClock.advanceTimeBy(ViewConfiguration.getLongPressTimeout() * 2L)
    }

    /** 从 [from] 拖到 [to] 再松开，都是屏幕上的位置，见 [at]。 */
    fun drag(from: Offset, to: Offset, pointer: Pointer = Pointer.FINGER) =
        gesture((0..DRAG_STEPS).map { from + (to - from) * (it / DRAG_STEPS.toFloat()) }, pointer)

    /** 写着 [text] 或者读屏念 [text] 的控件。 */
    fun node(text: String): SemanticsNodeInteraction =
        compose.onNode(says(text) and !hasAnyDescendant(says(text)), useUnmergedTree = true)

    fun SemanticsNodeInteraction.at(x: Float, y: Float): Offset {
        val node = fetchSemanticsNode()
        return node.positionOnScreen + Offset(node.size.width * x, node.size.height * y)
    }

    fun assertFocused(text: String) {
        compose.onNode(isFocused() and says(text)).assertExists("焦点不在“$text”上")
    }

    fun hasFocus(text: String): Boolean =
        compose.onAllNodes(isFocused() and says(text)).fetchSemanticsNodes().isNotEmpty()

    private fun says(text: String): SemanticsMatcher =
        hasText(text, substring = true) or hasContentDescription(text, substring = true)

    private fun gesture(path: List<Offset>, pointer: Pointer, beforeUp: () -> Unit = {}) {
        val downTime = SystemClock.uptimeMillis()
        fun send(action: Int, at: Offset) = inject(pointer.event(downTime, action, at))
        send(MotionEvent.ACTION_DOWN, path.first())
        path.drop(1).forEach { send(MotionEvent.ACTION_MOVE, it) }
        compose.waitForIdle()
        beforeUp()
        send(MotionEvent.ACTION_UP, path.last())
        compose.waitForIdle()
    }

    private fun inject(event: android.view.InputEvent) {
        check(instrumentation.uiAutomation.injectInputEvent(event, true)) { "系统没有收下 $event" }
    }

    private companion object {
        const val TIMEOUT_MS = 5_000L
        const val DRAG_STEPS = 12
    }
}

enum class Pointer(private val source: Int, private val toolType: Int, private val buttons: Int) {
    FINGER(InputDevice.SOURCE_TOUCHSCREEN, MotionEvent.TOOL_TYPE_FINGER, buttons = 0),
    MOUSE(InputDevice.SOURCE_MOUSE, MotionEvent.TOOL_TYPE_MOUSE, MotionEvent.BUTTON_PRIMARY),
    MOUSE_RIGHT(InputDevice.SOURCE_MOUSE, MotionEvent.TOOL_TYPE_MOUSE, MotionEvent.BUTTON_SECONDARY),
    ;

    internal fun event(downTime: Long, action: Int, at: Offset): MotionEvent {
        val properties = MotionEvent.PointerProperties().also {
            it.id = 0
            it.toolType = toolType
        }
        val coords = MotionEvent.PointerCoords().also {
            it.x = at.x
            it.y = at.y
            it.pressure = 1f
            it.size = 1f
        }
        return MotionEvent.obtain(
            downTime, SystemClock.uptimeMillis(), action, 1, arrayOf(properties), arrayOf(coords), 0,
            if (action == MotionEvent.ACTION_UP) 0 else buttons, 1f, 1f, 0, 0, source, 0,
        )
    }
}
