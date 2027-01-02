package io.github.gladtbam.koi

import android.graphics.Bitmap
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 拿着遥控器的人：看屏幕上写着什么、焦点在哪，再按键。按键从系统那里送，和真的遥控器走同一条路。
 *
 * 不用 Compose 的测试规则：它会换掉页面的时钟，整个应用里的等待和动画就和平时不一样了，播放时也等不到它要的“空闲”。
 */
internal class Viewer {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val roots = CopyOnWriteArrayList<ViewRootForTest>()

    init {
        // 页面、弹窗和面板各有一个
        onMain { ViewRootForTest.onViewCreatedCallback = { roots += it } }
    }

    fun press(vararg keyCodes: Int) = keyCodes.forEach {
        send(it)
        SystemClock.sleep(AFTER_KEY_MILLIS)
    }

    /** 按住 [keyCode]，收到两次重复才松开。 */
    fun hold(keyCode: Int) {
        send(keyCode, repeats = 2)
        SystemClock.sleep(AFTER_KEY_MILLIS)
    }

    /** 按下 [keyCode]，每隔 [repeatMillis] 收到一次重复，[repeats] 次后松开，不等画面反应。 */
    fun send(keyCode: Int, repeats: Int = 0, repeatMillis: Long = 0) {
        val downTime = SystemClock.uptimeMillis()
        fun inject(action: Int, repeat: Int = 0) {
            val event = KeyEvent(
                downTime, SystemClock.uptimeMillis(), action, keyCode, repeat, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0,
                0, InputDevice.SOURCE_DPAD,
            )
            check(instrumentation.uiAutomation.injectInputEvent(event, true)) { "系统没有收下 $event" }
        }
        for (repeat in 0..repeats) {
            if (repeat > 0) SystemClock.sleep(repeatMillis)
            inject(KeyEvent.ACTION_DOWN, repeat)
        }
        inject(KeyEvent.ACTION_UP)
    }

    fun type(text: String) = instrumentation.sendStringSync(text)

    /** 能拿到按键的那个窗口里，控件上写着（或者读屏念）的字。 */
    fun labels(): List<String> = nodes(merged = true) { it.label() }.filter { it.isNotBlank() }

    /** 焦点所在的控件上的字；没有焦点时为空。 */
    fun focused(): String = nodes(merged = true) { node ->
        node.label().takeIf { node.config.getOrNull(SemanticsProperties.Focused) == true }
    }.filterNotNull().firstOrNull().orEmpty()

    /** 有没有控件拿着焦点，没写字的也算。 */
    fun hasFocus(): Boolean =
        nodes(merged = false) { it.config.getOrNull(SemanticsProperties.Focused) == true }.any { it }

    /** 拿着焦点的控件按确认键有没有用。只是能滚动、给读屏停一下的文字没有。 */
    fun canPressFocused(): Boolean = nodes(merged = true) {
        it.config.getOrNull(SemanticsProperties.Focused) == true &&
            it.config.getOrNull(SemanticsActions.OnClick) != null
    }.any { it }

    /** 显示不全的文字。 */
    fun cutOff(): List<String> = nodes(merged = false) { node ->
        val layouts = mutableListOf<TextLayoutResult>()
        node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)
        layouts.firstOrNull()?.takeIf { it.isCutOff() }?.layoutInput?.text?.text
    }.filterNotNull()

    /** 从头看到尾：把当前窗口里能滚动的一直滚到底，收集一路上显示不全的文字。 */
    fun cutOffInWholePage(): Set<String> = buildSet {
        repeat(MAX_MOVES) {
            SystemClock.sleep(SETTLE_MILLIS)
            addAll(cutOff())
            if (!scrollDown()) return@buildSet
        }
    }

    /** 现在能按的控件，按上面写的字区分。 */
    fun clickable(): List<String> = nodes(merged = true) { node ->
        node.label().takeIf { node.config.getOrNull(SemanticsActions.OnClick) != null }
    }.filterNotNull().filter { it.isNotBlank() }

    /**
     * 从最上面一直按下键走到底，返回看得到、但没有走到过的控件。和焦点在同一行的算走到了，按左右键就能过去；
     * 分成左右两栏的页面，右边那栏也走一遍。
     */
    fun skippedGoingDown(): Set<String> {
        val seen = mutableSetOf<String>()
        val reached = mutableSetOf<String>()
        for (rightColumn in listOf(false, true)) {
            walk(KeyEvent.KEYCODE_DPAD_UP) {}
            if (rightColumn) {
                if (seen == reached) break
                press(KeyEvent.KEYCODE_DPAD_RIGHT)
                walk(KeyEvent.KEYCODE_DPAD_UP) {}
            }
            walk(KeyEvent.KEYCODE_DPAD_DOWN) { stops ->
                seen += stops.map { it.label }
                val focused = stops.firstOrNull { it.focused } ?: return@walk
                reached += stops.filter { it.isBeside(focused) }.map { it.label }
            }
        }
        return seen - reached
    }

    /** 一直按 [key]，直到焦点不再动；每到一处交给 [look]。 */
    private fun walk(key: Int, look: (List<Stop>) -> Unit) {
        var before: List<Stop>? = null
        repeat(MAX_STEPS) {
            // 滚动有动画，停下来才算
            var stops = stops()
            while (true) {
                SystemClock.sleep(POLL_MILLIS)
                val now = stops()
                if (now == stops) break
                stops = now
            }
            if (stops == before) return
            look(stops)
            before = stops
            press(key)
        }
        error("按了 $MAX_STEPS 下还没到头：${labels()}")
    }

    /** 能获得焦点的控件和它上下的位置。 */
    private data class Stop(val label: String, val focused: Boolean, val top: Float, val bottom: Float) {
        fun isBeside(other: Stop) = middle in other.top..other.bottom || other.middle in top..bottom

        private val middle get() = (top + bottom) / 2
    }

    private fun stops(): List<Stop> = nodes(merged = true) { node ->
        val focused = node.config.getOrNull(SemanticsProperties.Focused)
        if (focused == null || SemanticsProperties.Disabled in node.config || node.label().isBlank()) {
            return@nodes null
        }
        val top = node.positionInRoot.y
        Stop(node.label(), focused, top, top + node.size.height)
    }.filterNotNull()

    /** 按下字以 [label] 开头的控件，不移焦点；它不在屏幕上时返回 false。 */
    fun click(label: String): Boolean = nodes(merged = true) { it.takeIf { node -> node.label().startsWith(label) } }
        .firstNotNullOfOrNull { it?.config?.getOrNull(SemanticsActions.OnClick)?.action }
        ?.let { action -> onMain { action() } } ?: false

    /** 现在能收到按键的窗口；弹窗和面板各是一个窗口。都收不到时为空。 */
    fun window(): Any? = onMain { roots.lastOrNull { it.isShown() } }

    /** 等弹窗、面板打开。 */
    fun pause() = SystemClock.sleep(OPEN_MILLIS)

    /** 往下滚大半屏；到底了返回 false。 */
    fun scrollDown(): Boolean {
        val scrolled = nodes(merged = false) { node ->
            val range = node.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange)
            if (range == null || range.value() >= range.maxValue()) return@nodes false
            node.config.getOrNull(SemanticsActions.ScrollBy)?.action?.invoke(0f, node.size.height * SCROLL_SHARE) ==
                true
        }.any { it }
        if (scrolled) SystemClock.sleep(SCROLL_MILLIS)
        return scrolled
    }

    fun waitFor(text: String) = waitUntil("屏幕上出现“$text”") { labels().any { text in it } }

    fun waitForFocus(text: String) = waitUntil("焦点到“$text”上") { text in focused() }

    /** 一直按 [key]，直到焦点移到写着 [text] 的控件上。 */
    fun moveTo(text: String, key: Int) {
        repeat(MAX_MOVES) {
            if (text in focused()) return
            press(key)
        }
        waitForFocus(text)
    }

    /** 退出播放，直到焦点回到写着 [text] 的控件上。 */
    fun leavePlayer(text: String) = leavePlayer("焦点到“$text”上") { text in focused() }

    /** 退出播放，直到 [left]。要连按两次返回键；控制栏开着时第一次只收起它，那就再来一遍。 */
    fun leavePlayer(what: String, left: () -> Boolean) {
        repeat(MAX_BACKS) {
            press(KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_BACK)
            val deadline = SystemClock.uptimeMillis() + AFTER_BACK_MILLIS
            while (SystemClock.uptimeMillis() < deadline) {
                if (left()) return
                SystemClock.sleep(POLL_MILLIS)
            }
        }
        waitUntil(what, condition = left)
    }

    fun waitUntil(what: String, timeoutMillis: Long = TIMEOUT_MILLIS, condition: () -> Boolean) =
        waitUntil({ what }, timeoutMillis, condition)

    /** [what] 到没等到时才取，可以写上最后看到的样子。 */
    fun waitUntil(what: () -> String, timeoutMillis: Long = TIMEOUT_MILLIS, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + timeoutMillis
        while (!condition()) {
            check(SystemClock.uptimeMillis() < deadline) { "没等到${what()}。焦点在“${focused()}”，屏幕上有：${labels()}" }
            SystemClock.sleep(POLL_MILLIS)
        }
    }

    fun screenshot(): Bitmap = checkNotNull(instrumentation.uiAutomation.takeScreenshot()) { "截不了屏" }

    private fun <T> nodes(merged: Boolean, read: (SemanticsNode) -> T): List<T> = onMain {
        roots.filter { it.isShown() }
            .flatMap { it.semanticsOwner.getAllSemanticsNodes(mergingEnabled = merged) }
            .map(read)
    }

    private fun ViewRootForTest.isShown() = view.isAttachedToWindow && view.hasWindowFocus()

    private fun SemanticsNode.label(): String = (
        config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() +
            config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
        ).joinToString(" ")

    private fun TextLayoutResult.isCutOff() = hasVisualOverflow || (0 until lineCount).any(::isLineEllipsized)

    private fun <T> onMain(block: () -> T): T {
        var result: Result<T>? = null
        instrumentation.runOnMainSync { result = runCatching(block) }
        return checkNotNull(result).getOrThrow()
    }

    private companion object {
        const val TIMEOUT_MILLIS = 20_000L
        const val POLL_MILLIS = 100L
        const val AFTER_KEY_MILLIS = 150L
        const val SETTLE_MILLIS = 150L
        const val OPEN_MILLIS = 500L

        /** 滚动有动画。 */
        const val SCROLL_MILLIS = 400L
        const val SCROLL_SHARE = 0.7f
        const val AFTER_BACK_MILLIS = 4_000L
        const val MAX_MOVES = 60
        const val MAX_STEPS = 200
        const val MAX_BACKS = 4
    }
}
