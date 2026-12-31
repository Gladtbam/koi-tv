package io.github.gladtbam.koi.feature.player

import android.view.KeyEvent
import io.github.gladtbam.koi.core.data.RemoteKeyBindings
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/**
 * 童锁：开着时遥控器的按键都不起作用，包括返回键、媒体键和音量键，播放照常继续，放完一集接着放下一集。
 * 依次按 [UNLOCK_KEYS] 解锁，每按一个键都提示一次怎么解锁。
 *
 * 按键在 [PlayerActivity] 里先经过这里，再到播放页的控件：加载下一集时播放页上没有接按键的控件，也要挡得住、解得开。
 * 出错和播放结束时自己解开（[follow]），不会困在错误页上。主页键和电源键归系统，应用拦不住，也不该拦。
 *
 * 只在主线程上使用。
 */
internal class ChildLock {

    private val _active = MutableStateFlow(false)

    val active: StateFlow<Boolean> = _active.asStateFlow()

    private val _hints = MutableStateFlow(0)

    /** 每次要提示怎么解锁时加一。 */
    val hints: StateFlow<Int> = _hints.asStateFlow()

    /** 最近按下的几个键。 */
    private val recent = ArrayDeque<Int>()

    /** 上锁前按下、已经交给播放页的键：松开时也要交过去，不然播放页以为它还按着。 */
    private val passed = mutableSetOf<Int>()

    /** 按下时解了锁的键：松开和按住时的重复都不能再当作按了一下。 */
    private var unlockedBy: Int? = null

    fun lock() {
        if (_active.value) return
        recent.clear()
        _active.value = true
        hint()
    }

    fun unlock() {
        _active.value = false
        passed.clear()
    }

    /** 跟着播放页的情况 [ui]：出错了要能按“重试”“返回”，播放结束了锁也跟着没了。播放中解开时调用 [onUnlocked]，出错时错误页自己会说。 */
    suspend fun follow(ui: StateFlow<PlayerUiState>, onUnlocked: () -> Unit) = coroutineScope {
        launch { ui.collect { if (it.isStopped) unlock() } }
        active.drop(1).collect { locked ->
            if (!locked && (ui.value as? PlayerUiState.Ready)?.error == null) onUnlocked()
        }
    }

    fun hint() {
        _hints.value++
    }

    /** 播放页收到的每个按键都先到这里。返回 true 表示不再往下传。 */
    fun onKey(key: KeyInput): Boolean {
        val keyCode = key.keyCode
        if (!_active.value) {
            return isUnlockingPress(key) || run {
                if (key.down) passed += keyCode else passed -= keyCode
                false
            }
        }
        if (keyCode in POWER_KEYS || (!key.down && passed.remove(keyCode))) return false
        if (key.isFirstDown) {
            passed -= keyCode
            onPress(keyCode)
        }
        return true
    }

    /** 触摸和鼠标锁着时也不起作用，按下（[down]）时提示怎么解锁。返回 true 表示不再往下传。 */
    fun onTouch(down: Boolean): Boolean {
        if (!_active.value) return false
        if (down) hint()
        return true
    }

    /** Android 16 起返回键可能不当作按键发来。锁着时返回 true，不返回。 */
    fun onBack(): Boolean {
        if (!_active.value) return false
        onPress(KeyEvent.KEYCODE_BACK)
        return true
    }

    private fun onPress(keyCode: Int) {
        recent += RemoteKeyBindings.canonical(keyCode)
        if (recent.size > UNLOCK_KEYS.size) recent.removeFirst()
        if (recent == UNLOCK_KEYS) {
            unlockedBy = keyCode
            unlock()
        } else {
            hint()
        }
    }

    /** 还是解锁的那一下：没松开，或者刚松开。 */
    private fun isUnlockingPress(key: KeyInput): Boolean {
        if (key.keyCode != unlockedBy) return false
        if (!key.down || key.isFirstDown) unlockedBy = null
        return !key.isFirstDown
    }

    internal companion object {
        /** 上、上、下、下、确认。小孩乱按时很难正好按出来，大人不用记密码。 */
        val UNLOCK_KEYS = listOf(
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_DOWN,
            RemoteKeyBindings.CONFIRM,
        )

        /** 平时到不了应用；真的到了也要放过去，不能让电视关不掉。 */
        val POWER_KEYS = setOf(
            KeyEvent.KEYCODE_POWER,
            KeyEvent.KEYCODE_TV_POWER,
            KeyEvent.KEYCODE_SLEEP,
            KeyEvent.KEYCODE_WAKEUP,
        )
    }
}
