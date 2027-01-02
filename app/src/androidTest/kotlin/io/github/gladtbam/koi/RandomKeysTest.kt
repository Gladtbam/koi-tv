package io.github.gladtbam.koi

import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import androidx.test.platform.app.InstrumentationRegistry
import io.github.gladtbam.koi.core.ui.R as UiR
import java.util.ArrayDeque
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeNotNull
import org.junit.Before
import org.junit.Test

/**
 * 用遥控器的键随机乱按，看会不会崩溃、卡住，或者焦点丢了、按什么都没反应。别的测试按固定的步骤走，碰不到奇怪的顺序。
 *
 * 平时跳过，给了测试参数 `randomMinutes` 才跑。每一轮从首页开始，用自己的种子，出了问题先只重放那一轮：
 * `-e randomMinutes 1 -e randomSeed <报告里的种子>`。设置每一轮都恢复默认的，首页布局、收藏这些会带到下一轮，
 * 重放不出来时从那次的第一个种子开始。默认用测试自己开的假服务器；
 * 给 `randomServer`（地址，账号和密码都是 demo）、`randomFilm`（首页上的一部片）可以换成片子多的，只能是本机的假服务器：会乱点收藏、删除。
 * 崩溃时测试跟着一起没了，最后按了什么看 logcat 里的 RandomKeys。
 */
class RandomKeysTest {

    private val arguments = InstrumentationRegistry.getArguments()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val minutes: Long? = arguments.getString("randomMinutes")?.toLong()
    private val koi = arguments.getString("randomServer")
        ?.let { KoiUnderTest(TestAccount(it, "demo", "demo", checkNotNull(arguments.getString("randomFilm")))) }
        ?: KoiUnderTest()
    private val viewer = koi.viewer
    private val scanHint by lazy { koi.string(UiR.string.ui_lan_open) }
    private val problems = linkedSetOf<String>()
    private val recent = ArrayDeque<String>()

    @Before
    fun 先看要不要跑() = assumeNotNull(minutes)

    @Test
    fun 随机乱按_不崩溃_不卡住_焦点不丢() {
        val deadline = SystemClock.uptimeMillis() + checkNotNull(minutes) * 60_000
        var seed = arguments.getString("randomSeed")?.toInt() ?: 1
        do {
            // 前面乱按的可能弄得首页打不开：也算问题，连同已经发现的一起报告
            val opened = runCatching { round(seed) }.onFailure { report(seed, 0, "这一轮没能跑下去：$it") }.isSuccess
            seed++
        } while (opened && SystemClock.uptimeMillis() < deadline)
        assertEquals("种子 $seed 之前发现的问题", emptySet<String>(), problems)
    }

    private fun round(seed: Int) {
        Log.i(TAG, "种子 $seed")
        recent.clear()
        koi.open()
        val random = Random(seed)
        if (random.nextInt(4) != 0) startFromDrawer(random)
        var before = emptyList<String>()
        var pressed = 0
        var unchanged = 0
        repeat(KEYS_IN_ROUND) { index ->
            val key = KEYS.pick(random)
            if (key in MOVING_KEYS) pressed++ else pressed = 0
            unchanged++
            val held = random.nextInt(100) < HELD_PERCENT
            press(key, held)
            // 有时按得很快，不等画面反应过来
            SystemClock.sleep(random.nextLong(MAX_GAP_MILLIS))
            if (index % CHECK_EVERY != 0) return@repeat
            if (!checkOnScreen(seed, index)) return
            val now = viewer.labels() + viewer.focused()
            Log.d(TAG, "在 ${now.first()}，焦点“${viewer.focused()}”")
            if (now != before) {
                pressed = 0
                unchanged = 0
            }
            before = now
            if (pressed < STUCK_KEYS || keyboardShown() || unlock()) return@repeat
            // 有的页面只有文字或者二维码，本来就只能按返回键
            val onlyBack = !viewer.canPressFocused() || viewer.focused().startsWith(scanHint)
            if (!onlyBack || unchanged >= HUNG_KEYS) {
                report(seed, index, "按了 $unchanged 下都没有变化，最后 $pressed 下是方向键和确认键")
                return
            }
        }
    }

    /** 从侧栏随便进一个入口：只靠乱按，很少碰得到设置和各个媒体库。 */
    private fun startFromDrawer(random: Random) {
        press(KeyEvent.KEYCODE_DPAD_LEFT, held = false)
        SystemClock.sleep(MAX_GAP_MILLIS)
        repeat(random.nextInt(DRAWER_ITEMS)) { press(KeyEvent.KEYCODE_DPAD_DOWN, held = false) }
        press(KeyEvent.KEYCODE_DPAD_CENTER, held = false)
        SystemClock.sleep(MAX_GAP_MILLIS)
    }

    /** 焦点在不在、是不是还在 Koi 里。这一轮不能接着按了时返回 false。 */
    private fun checkOnScreen(seed: Int, index: Int): Boolean {
        if (waitUntil(WINDOW_MILLIS) { viewer.window() != null }) {
            if (waitUntil(FOCUS_MILLIS) { viewer.hasFocus() || viewer.window() == null }) return true
            report(seed, index, "焦点丢了")
            return false
        }
        val outside = shell("dumpsys window").lineSequence().firstOrNull { "mCurrentFocus" in it }.orEmpty().trim()
        // 在首页按返回键会退出，设置里有几项会打开系统设置
        if (EXPECTED_OUTSIDE.none { it in outside }) report(seed, index, "不在 Koi 里：$outside")
        return false
    }

    /** 系统的屏幕键盘开着时方向键归它管，Koi 的页面不变。 */
    private fun keyboardShown(): Boolean = "mInputShown=true" in shell("dumpsys input_method")

    /** 打开了童锁时按解锁的几个键。别的情况下这几个键也该有反应。 */
    private fun unlock(): Boolean {
        val locked = viewer.labels()
        listOf(
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_CENTER,
        ).forEach { press(it, held = false) }
        return waitUntil(UNLOCK_MILLIS) { viewer.labels() != locked }
    }

    private fun press(keyCode: Int, held: Boolean) {
        val name = KeyEvent.keyCodeToString(keyCode).removePrefix("KEYCODE_") + if (held) "（按住）" else ""
        if (recent.size == KEPT_KEYS) recent.removeFirst()
        recent += name
        Log.i(TAG, name)
        viewer.send(keyCode, repeats = if (held) HELD_REPEATS else 0, repeatMillis = SYSTEM_REPEAT_MILLIS)
    }

    private fun report(seed: Int, index: Int, what: String) {
        val where = "焦点“${viewer.focused()}”，屏幕上有 ${viewer.labels().take(SHOWN_LABELS)}"
        val problem = "种子 $seed 第 $index 下：$what。$where。最后按的：${recent.joinToString(" ")}"
        Log.e(TAG, problem)
        problems += problem
    }

    private fun waitUntil(timeoutMillis: Long, condition: () -> Boolean): Boolean {
        val deadline = SystemClock.uptimeMillis() + timeoutMillis
        while (!condition()) {
            if (SystemClock.uptimeMillis() > deadline) return false
            SystemClock.sleep(POLL_MILLIS)
        }
        return true
    }

    private fun shell(command: String): String =
        android.os.ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command))
            .use { it.readBytes().decodeToString() }

    private fun List<Pair<Int, Int>>.pick(random: Random): Int {
        var left = random.nextInt(sumOf { it.second })
        return first { (_, weight) ->
            left -= weight
            left < 0
        }.first
    }

    private companion object {
        const val TAG = "RandomKeys"
        const val KEYS_IN_ROUND = 300
        const val HELD_PERCENT = 6
        const val HELD_REPEATS = 12

        /** 按住时系统每隔这么久重复一次。 */
        const val SYSTEM_REPEAT_MILLIS = 50L
        const val MAX_GAP_MILLIS = 250L
        const val CHECK_EVERY = 5
        const val DRAWER_ITEMS = 8

        /** 上次变化、上次按返回键以后，按了这么多下方向键和确认键都没有反应，就算卡住了。 */
        const val STUCK_KEYS = 20

        /** 算上返回键和别的键，按了这么多下都没有反应：只有文字的页面也早就该退出去了。 */
        const val HUNG_KEYS = 60
        const val WINDOW_MILLIS = 6_000L
        const val FOCUS_MILLIS = 4_000L
        const val UNLOCK_MILLIS = 1_000L
        const val POLL_MILLIS = 50L
        const val KEPT_KEYS = 40
        const val SHOWN_LABELS = 12

        val MOVING_KEYS = setOf(
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_CENTER,
        )

        /** 各个键和它们出现得多频繁。 */
        val KEYS = listOf(
            KeyEvent.KEYCODE_DPAD_DOWN to 24,
            KeyEvent.KEYCODE_DPAD_RIGHT to 22,
            KeyEvent.KEYCODE_DPAD_UP to 14,
            KeyEvent.KEYCODE_DPAD_LEFT to 14,
            KeyEvent.KEYCODE_DPAD_CENTER to 24,
            KeyEvent.KEYCODE_BACK to 7,
            KeyEvent.KEYCODE_MENU to 2,
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE to 2,
            KeyEvent.KEYCODE_MEDIA_NEXT to 1,
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD to 1,
            KeyEvent.KEYCODE_INFO to 1,
            KeyEvent.KEYCODE_CAPTIONS to 1,
        )

        val EXPECTED_OUTSIDE =
            listOf("launcher", "tvsettings", "com.android.settings", "com.android.tv.settings", "permissioncontroller")
    }
}
