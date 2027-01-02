package io.github.gladtbam.koi.core.designsystem

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.Window
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider

/** 只给鼠标和触摸用的点击；[action] 为 null 时点了没有反应，也不会点到它盖住的东西。 */
private class PointerTarget(val action: (() -> Unit)?)

private val PointerTargetKey = SemanticsPropertyKey<PointerTarget>("KoiPointerTarget")

/** 用鼠标或手指点一下时执行 [onTap]。按钮、卡片这类按确认键有反应的不用加，见 [PointerRoot]。 */
fun Modifier.pointerTap(onTap: () -> Unit): Modifier = semantics { this[PointerTargetKey] = PointerTarget(onTap) }

/** 盖在别的内容上的面板用：点面板的空白处不会点到它下面的东西。 */
fun Modifier.blocksPointer(): Modifier = semantics { this[PointerTargetKey] = PointerTarget(action = null) }

/** 按下、松开、拖动或者滚滚轮时调用，不影响控件自己的处理。鼠标只是移过去的不算。 */
fun Modifier.onPointerActivity(onActivity: () -> Unit): Modifier = pointerInput(onActivity) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.type == PointerEventType.Scroll ||
                event.changes.any { it.pressed || it.previousPressed }
            ) {
                onActivity()
            }
        }
    }
}

/**
 * 每个窗口的最外层：让鼠标（空中飞鼠）和触摸能用，手机上按的键也送到这里（[RemoteInput]），按键音也在这里响（[KeySounds]）。
 *
 * 电视上的控件（tv-material）只认按键，点了没有反应。这里找出点中的控件，执行它自己的“按下”和“长按”，
 * 和读屏软件双击时走同一条路，所以新加的按钮、卡片不用另外处理。滚动由列表自己处理：开始滚动以后就不算点击。
 */
@Composable
fun PointerRoot(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val view = LocalView.current
    val sounds = LocalKeySounds.current
    DisposableEffect(view, sounds) {
        // Compose 自己的按键音都从这个 View 上放出来
        view.isSoundEffectsEnabled = false
        val input = view.findWindow()?.input()
        val player = sounds?.let { KeySoundPlayer(view, it) }
        input?.keySounds = player
        onDispose { if (input?.keySounds === player) input?.keySounds = null }
    }
    ReceiveRemoteInput()
    // 类名里的 Test 指的是测试也用它；它就是 Compose 每个窗口的根，正式版里也有
    val root = view as? RootForTest
    val position = remember { arrayOfNulls<LayoutCoordinates>(1) }
    Box(
        modifier = modifier
            .onGloballyPositioned { position[0] = it }
            .then(
                if (root == null) {
                    Modifier
                } else {
                    Modifier.pointerInput(root) {
                        awaitEachGesture {
                            handleTap { at ->
                                position[0]?.let {
                                    root.semanticsOwner.unmergedRootSemanticsNode.targetAt(it.localToRoot(at))
                                }
                            }
                        }
                    }
                },
            ),
        propagateMinConstraints = true,
    ) { content() }
}

/** 弹窗都用它：弹窗是单独的窗口，要自己隐藏系统栏、接鼠标和触摸。 */
@Composable
fun KoiDialog(
    onDismissRequest: () -> Unit,
    properties: DialogProperties = DialogProperties(),
    content: @Composable () -> Unit,
) {
    Dialog(onDismissRequest, properties) {
        HideSystemBarsInDialog()
        PointerRoot(content = content)
    }
}

/** 处理一次点击：松开时算点，按住不放算长按。控件自己用掉的（进度条、输入框）、滚动了的都不算。 */
private suspend fun AwaitPointerEventScope.handleTap(find: (Offset) -> SemanticsNode?) {
    val down = awaitFirstDown()
    val target = find(down.position) ?: return
    val longClick = target.config.getOrNull(SemanticsActions.OnLongClick)?.action
    val up = if (longClick == null || target.isDisabled) {
        waitForUpOrCancellation()
    } else {
        try {
            withTimeout(viewConfiguration.longPressTimeoutMillis) { waitForUpOrCancellation() }
        } catch (_: PointerEventTimeoutCancellationException) {
            target.requestFocus()
            longClick()
            null
        }
    } ?: return
    up.consume()
    // 按下以后页面可能变了，按现在的来；移到别的控件上才松开的不算
    val released = find(up.position)?.takeIf { it.id == target.id && !it.isDisabled } ?: return
    val pointerTarget = released.config.getOrNull(PointerTargetKey)
    val click = if (pointerTarget != null) {
        pointerTarget.action
    } else {
        released.config.getOrNull(SemanticsActions.OnClick)?.action
    }
    if (click == null) return
    released.requestFocus()
    click()
}

/** 正在把焦点放到鼠标或手指点的地方：列表“焦点进来时回到上次那一项”的规则这时不管。只在主线程上用。 */
object PointerFocus {
    var isMoving = false
        internal set
}

private val SemanticsNode.isDisabled: Boolean get() = SemanticsProperties.Disabled in config

/** 焦点先到点的地方，之后用遥控器就从这里开始。 */
private fun SemanticsNode.requestFocus() {
    val request = generateSequence(this) {
        it.parent
    }.firstNotNullOfOrNull { it.config.getOrNull(SemanticsActions.RequestFocus)?.action } ?: return
    PointerFocus.isMoving = true
    try {
        // 焦点从外面进来时，Compose 的 focusRestorer 会把它改到上次那一项；已经在里面了就不会，所以再请求一次
        repeat(2) { request() }
    } finally {
        PointerFocus.isMoving = false
    }
}

/** [at] 处最上面、最里面的能点的控件。后画的盖在先画的上面，所以倒着找。 */
private fun SemanticsNode.targetAt(at: Offset): SemanticsNode? {
    children.asReversed().firstNotNullOfOrNull { it.targetAt(at) }?.let { return it }
    val clickable = PointerTargetKey in config || SemanticsActions.OnClick in config
    return takeIf { clickable && layoutInfo.isPlaced && at in boundsInRoot }
}

private fun View.findWindow(): Window? {
    (parent as? DialogWindowProvider)?.let { return it.window }
    return findActivity()?.window
}

/** 弹窗的是打开它的那个页面。 */
internal fun View.findActivity(): Activity? = generateSequence(context) {
    (it as? ContextWrapper)?.baseContext
}.firstNotNullOfOrNull { context: Context -> context as? Activity }

private fun Window.input(): WindowInput? {
    val current = callback ?: return null
    return current as? WindowInput ?: WindowInput(current).also { callback = it }
}

/**
 * 窗口收到的按键和触摸先到这里。
 *
 * 按住鼠标左键时当作手指：Compose 的列表不让鼠标拖着滚动，只认滚轮，而空中飞鼠大多没有滚轮。
 * 别的键用不到，不往下传：Compose 收到没有控件处理的鼠标按下会清掉焦点，之后遥控器要多按一下才有反应。
 */
private class WindowInput(private val callback: Window.Callback) : Window.Callback by callback {
    private var otherButton = false

    var keySounds: KeySoundPlayer? = null

    override fun dispatchKeyEvent(event: KeyEvent): Boolean =
        keySounds?.around(event, callback::dispatchKeyEvent) ?: callback.dispatchKeyEvent(event)

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.getToolType(0) != MotionEvent.TOOL_TYPE_MOUSE) return callback.dispatchTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_DOWN) otherButton = event.buttonState and OTHER_BUTTONS != 0
        if (otherButton) return true
        val touch = event.toTouch()
        return try {
            callback.dispatchTouchEvent(touch)
        } finally {
            touch.recycle()
        }
    }

    // Kotlin 的委托不带接口里有默认实现的方法
    override fun onPointerCaptureChanged(hasCapture: Boolean) = callback.onPointerCaptureChanged(hasCapture)
}

private const val OTHER_BUTTONS =
    MotionEvent.BUTTON_SECONDARY or MotionEvent.BUTTON_TERTIARY or MotionEvent.BUTTON_BACK or MotionEvent.BUTTON_FORWARD

private fun MotionEvent.toTouch(): MotionEvent {
    val properties = Array(pointerCount) { index ->
        MotionEvent.PointerProperties().also {
            getPointerProperties(index, it)
            it.toolType = MotionEvent.TOOL_TYPE_FINGER
        }
    }
    val coords = Array(pointerCount) { index -> MotionEvent.PointerCoords().also { getPointerCoords(index, it) } }
    return MotionEvent.obtain(
        downTime, eventTime, action, pointerCount, properties, coords, metaState,
        0, xPrecision, yPrecision, deviceId, edgeFlags, InputDevice.SOURCE_TOUCHSCREEN, flags,
    )
}
