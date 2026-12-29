package io.github.gladtbam.koi.core.data

import android.view.KeyEvent
import io.github.gladtbam.koi.core.model.RemoteAction
import io.github.gladtbam.koi.core.model.RemoteKeyHelp

/** 播放页用的按键对应：按一下和长按各一份，都不含无操作的键。 */
data class KeyBindings(val press: Map<Int, RemoteAction>, val longPress: Map<Int, RemoteAction>) {
    /**
     * 简洁界面用的：长按上下键默认换音轨、换字幕，按久一点就会误触，换了以后整部剧都记住，控制栏上又没有按钮换回来，
     * 所以不要。自己绑到别的键上的照常。
     */
    fun simple(): KeyBindings = copy(
        longPress = longPress.filterNot { (key, action) ->
            action in TRACK_ACTIONS && action == RemoteKeyBindings.LONG_PRESS_DEFAULTS[key]
        },
    )

    private companion object {
        val TRACK_ACTIONS = setOf(RemoteAction.NEXT_AUDIO, RemoteAction.NEXT_SUBTITLE)
    }
}

/**
 * 遥控器按键和操作的对应。按键用 Android 的按键码（[KeyEvent] 的 KEYCODE_*）。
 *
 * 默认照 Kodi：只有方向键、确认键、菜单键和媒体键有对应，其他键要自己在设置里加。设置里只存和默认不同的部分。
 * 方向键和确认键在控制栏或面板打开时用来移动焦点，只在控制栏收起时按这里的对应执行，按一下也不能设成无操作，
 * 免得控制栏收起后什么都按不出来。
 *
 * 每个键还可以有长按的操作（按住约半秒算长按）。键有长按的操作时，按一下要等松开才执行；
 * 按一下是“按住连续执行”的操作（快退快进、逐帧、调字幕时间）的键没有长按。
 */
object RemoteKeyBindings {

    /** 确认键。出现“跳过片头”等提示时，控制栏收起时按它跳过，不按绑定执行。 */
    const val CONFIRM: Int = KeyEvent.KEYCODE_DPAD_CENTER

    /** 方向键和确认键。 */
    val NAVIGATION_KEYS: List<Int> = listOf(
        KeyEvent.KEYCODE_DPAD_CENTER,
        KeyEvent.KEYCODE_DPAD_UP,
        KeyEvent.KEYCODE_DPAD_DOWN,
        KeyEvent.KEYCODE_DPAD_LEFT,
        KeyEvent.KEYCODE_DPAD_RIGHT,
    )

    // 系统会把应用不处理的这些键转给正在播放的媒体会话
    private val MEDIA_KEYS = setOf(
        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
        KeyEvent.KEYCODE_MEDIA_PLAY,
        KeyEvent.KEYCODE_MEDIA_PAUSE,
        KeyEvent.KEYCODE_MEDIA_REWIND,
        KeyEvent.KEYCODE_MEDIA_FAST_FORWARD,
        KeyEvent.KEYCODE_MEDIA_PREVIOUS,
        KeyEvent.KEYCODE_MEDIA_NEXT,
        KeyEvent.KEYCODE_MEDIA_STOP,
    )

    /** 播放、暂停、快进、上一曲这类媒体键。 */
    fun isMediaKey(keyCode: Int): Boolean = keyCode in MEDIA_KEYS

    /** 主键盘区的 0–9。小键盘的数字按 [canonical] 当作它们。 */
    val DIGIT_KEYS: List<Int> = (KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9).toList()

    /** 按住时才有用的操作：连续执行，或者一直到松开。按一下是这些操作的键没有长按。 */
    val HOLD_ACTIONS: Set<RemoteAction> = setOf(
        RemoteAction.SCRUB_BACK,
        RemoteAction.SCRUB_FORWARD,
        RemoteAction.FRAME_BACK,
        RemoteAction.FRAME_FORWARD,
        RemoteAction.SUBTITLE_EARLIER,
        RemoteAction.SUBTITLE_LATER,
        RemoteAction.FAST_WHILE_HELD,
    )

    /** 按一下的默认对应。确认键照 Koi 原来的习惯是播放/暂停（Kodi 是打开控制栏，放在了长按）。 */
    val DEFAULTS: Map<Int, RemoteAction> = buildMap {
        put(KeyEvent.KEYCODE_DPAD_CENTER, RemoteAction.PLAY_PAUSE)
        put(KeyEvent.KEYCODE_DPAD_UP, RemoteAction.CHAPTER_OR_BIG_STEP_FORWARD)
        put(KeyEvent.KEYCODE_DPAD_DOWN, RemoteAction.CHAPTER_OR_BIG_STEP_BACK)
        put(KeyEvent.KEYCODE_DPAD_LEFT, RemoteAction.SCRUB_BACK)
        put(KeyEvent.KEYCODE_DPAD_RIGHT, RemoteAction.SCRUB_FORWARD)
        put(KeyEvent.KEYCODE_MENU, RemoteAction.SHOW_CONTROLS)
        put(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, RemoteAction.PLAY_PAUSE)
        put(KeyEvent.KEYCODE_MEDIA_PLAY, RemoteAction.PLAY)
        put(KeyEvent.KEYCODE_MEDIA_PAUSE, RemoteAction.PAUSE)
        put(KeyEvent.KEYCODE_MEDIA_REWIND, RemoteAction.SCRUB_BACK)
        put(KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, RemoteAction.SCRUB_FORWARD)
        put(KeyEvent.KEYCODE_MEDIA_PREVIOUS, RemoteAction.PREVIOUS_CHAPTER)
        put(KeyEvent.KEYCODE_MEDIA_NEXT, RemoteAction.NEXT_CHAPTER)
        put(KeyEvent.KEYCODE_MEDIA_STOP, RemoteAction.EXIT)
    }

    /** 长按的默认对应，照 Kodi：长按上换音轨、长按下换字幕；长按确认键打开控制栏。 */
    val LONG_PRESS_DEFAULTS: Map<Int, RemoteAction> = buildMap {
        put(KeyEvent.KEYCODE_DPAD_CENTER, RemoteAction.SHOW_CONTROLS)
        put(KeyEvent.KEYCODE_DPAD_UP, RemoteAction.NEXT_AUDIO)
        put(KeyEvent.KEYCODE_DPAD_DOWN, RemoteAction.NEXT_SUBTITLE)
    }

    // 系统要用的键：返回、主页、音量、电源、语音助手和搜索
    private val RESERVED = setOf(
        KeyEvent.KEYCODE_UNKNOWN,
        KeyEvent.KEYCODE_BACK,
        KeyEvent.KEYCODE_ESCAPE,
        KeyEvent.KEYCODE_HOME,
        KeyEvent.KEYCODE_APP_SWITCH,
        KeyEvent.KEYCODE_VOLUME_UP,
        KeyEvent.KEYCODE_VOLUME_DOWN,
        KeyEvent.KEYCODE_VOLUME_MUTE,
        KeyEvent.KEYCODE_MUTE,
        KeyEvent.KEYCODE_POWER,
        KeyEvent.KEYCODE_SLEEP,
        KeyEvent.KEYCODE_WAKEUP,
        KeyEvent.KEYCODE_TV_POWER,
        KeyEvent.KEYCODE_ASSIST,
        KeyEvent.KEYCODE_VOICE_ASSIST,
        KeyEvent.KEYCODE_SEARCH,
    )

    private const val HELP_MAX_OTHERS = 2

    /** 归系统管、不能设置的键。 */
    fun isReserved(keyCode: Int): Boolean = canonical(keyCode) in RESERVED

    /** 同一个键的不同写法：小键盘的数字当作主键盘的数字，回车当作确认键。 */
    fun canonical(keyCode: Int): Int = when (keyCode) {
        in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 ->
            keyCode - KeyEvent.KEYCODE_NUMPAD_0 +
                KeyEvent.KEYCODE_0
        KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> KeyEvent.KEYCODE_DPAD_CENTER
        else -> keyCode
    }

    /**
     * 按键说明里列出的键：方向键和确认键，再加别的有操作的键，最多 [HELP_MAX_OTHERS] 个，免得一屏放不下。
     * 播放、暂停这类媒体键还是默认的操作时不列，键上就画着；十个数字键操作都相同时合成一行。
     */
    fun help(bindings: KeyBindings): List<RemoteKeyHelp> {
        fun row(keys: List<Int>) = RemoteKeyHelp(keys, bindings.press[keys.first()], bindings.longPress[keys.first()])
        val digits = DIGIT_KEYS.map { row(listOf(it)) }
        val digitRows = if (digits.distinctBy { it.press to it.longPress }.size == 1) {
            listOf(row(DIGIT_KEYS))
        } else {
            digits
        }
        val others = (bindings.press.keys + bindings.longPress.keys)
            .filter { it !in NAVIGATION_KEYS && it !in DIGIT_KEYS }
            .filterNot { isMediaKey(it) && bindings.press[it] == DEFAULTS[it] && it !in bindings.longPress }
            .sorted()
            .map { row(listOf(it)) }
        val shown = (others + digitRows).filter { it.press != null || it.longPress != null }.take(HELP_MAX_OTHERS)
        return NAVIGATION_KEYS.map { row(listOf(it)) } + shown
    }

    fun isNavigation(keyCode: Int): Boolean = canonical(keyCode) in NAVIGATION_KEYS

    /** 数字键上的数字；不是数字键时为 null。 */
    fun digit(keyCode: Int): Int? = canonical(keyCode).takeIf { it in DIGIT_KEYS }?.minus(KeyEvent.KEYCODE_0)

    /** 设置里存的和默认不同的部分，加上默认的，得出每个键按一下的操作。存的名字认不出来时按默认。无操作的键不在结果里。 */
    fun resolve(overrides: Map<Int, String>): Map<Int, RemoteAction> = merge(DEFAULTS, overrides, ::actionsFor)

    /**
     * 每个键长按的操作，算法同 [resolve]。按一下（按 [overrides] 算）是按住连续执行的操作的键不在结果里，
     * 它们按住就是连续执行。
     */
    fun resolveLongPress(overrides: Map<Int, String>, longPressOverrides: Map<Int, String>): Map<Int, RemoteAction> {
        val press = resolve(overrides)
        return merge(LONG_PRESS_DEFAULTS, longPressOverrides, ::longPressActionsFor)
            .filterKeys { hasLongPress(press[it]) }
    }

    fun resolveAll(overrides: Map<Int, String>, longPressOverrides: Map<Int, String>): KeyBindings =
        KeyBindings(press = resolve(overrides), longPress = resolveLongPress(overrides, longPressOverrides))

    /** 按一下是 [pressAction] 的键能不能设长按（null 表示按一下没有操作）。 */
    fun hasLongPress(pressAction: RemoteAction?): Boolean = pressAction !in HOLD_ACTIONS

    private fun merge(
        defaults: Map<Int, RemoteAction>,
        overrides: Map<Int, String>,
        allowed: (Int) -> List<RemoteAction>,
    ): Map<Int, RemoteAction> {
        val result = defaults.toMutableMap()
        overrides.forEach { (key, name) ->
            val action = RemoteAction.entries.firstOrNull { it.name == name } ?: return@forEach
            // 设置页里选不到系统的键，但导入的文件可能被改过
            if (!isReserved(key) && action in allowed(key)) result[key] = action
        }
        return result.filterValues { it != RemoteAction.NONE }
    }

    /** [keyCode] 能选的操作：数字键才有“跳到几成”，方向键和确认键不能设成无操作。 */
    fun actionsFor(keyCode: Int): List<RemoteAction> = RemoteAction.entries.filter { action ->
        when (action) {
            RemoteAction.JUMP_BY_DIGIT -> canonical(keyCode) in DIGIT_KEYS
            RemoteAction.NONE -> !isNavigation(keyCode)
            else -> true
        }
    }

    /**
     * [keyCode] 长按能选的操作：没有按住连续执行的操作（按住加速可以，长按之后不松开就一直加速），
     * 数字键才有“跳到几成”，都能设成无操作。
     */
    fun longPressActionsFor(keyCode: Int): List<RemoteAction> = RemoteAction.entries.filter { action ->
        when (action) {
            RemoteAction.FAST_WHILE_HELD -> true
            in HOLD_ACTIONS -> false
            RemoteAction.JUMP_BY_DIGIT -> canonical(keyCode) in DIGIT_KEYS
            else -> true
        }
    }

    /** 把 [keys] 按一下都设成 [action] 后要存的部分：和默认一样的不存，不是默认键的无操作也不存。 */
    fun withAction(overrides: Map<Int, String>, keys: Collection<Int>, action: RemoteAction): Map<Int, String> =
        withOverride(overrides, keys, action, DEFAULTS, ::actionsFor)

    /** 把 [keys] 长按都设成 [action] 后要存的部分，规则同 [withAction]。 */
    fun withLongPressAction(
        longPressOverrides: Map<Int, String>,
        keys: Collection<Int>,
        action: RemoteAction,
    ): Map<Int, String> = withOverride(longPressOverrides, keys, action, LONG_PRESS_DEFAULTS, ::longPressActionsFor)

    private fun withOverride(
        overrides: Map<Int, String>,
        keys: Collection<Int>,
        action: RemoteAction,
        defaults: Map<Int, RemoteAction>,
        allowed: (Int) -> List<RemoteAction>,
    ): Map<Int, String> {
        val result = overrides.toMutableMap()
        keys.map(::canonical).forEach { key ->
            if (isReserved(key) || action !in allowed(key)) return@forEach
            val default = defaults[key] ?: RemoteAction.NONE
            if (action == default) result.remove(key) else result[key] = action.name
        }
        return result
    }
}
