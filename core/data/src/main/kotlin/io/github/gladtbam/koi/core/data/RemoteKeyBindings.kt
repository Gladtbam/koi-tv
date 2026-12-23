package io.github.gladtbam.koi.core.data

import android.view.KeyEvent

/**
 * 播放页里遥控器按键能做的操作。名字存进设置文件（见 [PlaybackSettings.remoteKeyBindings]），改名会让旧设置失效。
 */
enum class RemoteAction {
    PLAY_PAUSE,
    PLAY,
    PAUSE,

    /** 快退、快进：按住加速，松开一会儿后跳过去。 */
    SCRUB_BACK,
    SCRUB_FORWARD,

    /** 直接后退、前进，和控制栏上的按钮一样，秒数见 SeekSeconds。 */
    SEEK_BACK,
    SEEK_FORWARD,
    PREVIOUS_CHAPTER,
    NEXT_CHAPTER,

    /** 上一章、下一章；没有章节（或者已经是最后一章）时后退、前进一大步，见 Kodi 的 ChapterOrBigStep。 */
    CHAPTER_OR_BIG_STEP_BACK,
    CHAPTER_OR_BIG_STEP_FORWARD,

    /** 数字键跳到片长的几成：1 是 10%，0 回到开头。只有数字键能选。 */
    JUMP_BY_DIGIT,

    /** 打开输入时间的面板；数字键绑定它时，按下的数字就是输入的第一位。 */
    JUMP_TO_TIME,
    PREVIOUS_EPISODE,
    NEXT_EPISODE,
    SHOW_CONTROLS,
    SUBTITLE_PANEL,
    AUDIO_PANEL,
    QUALITY_PANEL,
    SPEED_PANEL,
    PICTURE_SIZE_PANEL,
    SLEEP_TIMER_PANEL,
    CHAPTER_PANEL,
    PLAYBACK_INFO,

    /** 换到下一条字幕，最后一条之后是关闭字幕。 */
    NEXT_SUBTITLE,

    /** 换到下一条能播放的音轨。 */
    NEXT_AUDIO,
    SUBTITLE_EARLIER,
    SUBTITLE_LATER,

    /** 跳到上一句字幕开始的地方重听；这句已经说了一会儿时回到这句的开头。 */
    PREVIOUS_SUBTITLE_LINE,

    /** 跳到下一句字幕。 */
    NEXT_SUBTITLE_LINE,

    /** 打开或关掉夜间模式。 */
    TOGGLE_NIGHT_MODE,
    EXIT,

    /** 不做任何事，按键交给系统。 */
    NONE,
}

/** 播放页用的按键对应：按一下和长按各一份，都不含无操作的键。 */
data class KeyBindings(
    val press: Map<Int, RemoteAction>,
    val longPress: Map<Int, RemoteAction>,
)

/**
 * 遥控器按键和操作的对应。按键用 Android 的按键码（[KeyEvent] 的 KEYCODE_*）。
 *
 * 默认照 Kodi：只有方向键、确认键、菜单键和媒体键有对应，其他键要自己在设置里加。设置里只存和默认不同的部分。
 * 方向键和确认键在控制栏或面板打开时用来移动焦点，只在控制栏收起时按这里的对应执行，按一下也不能设成无操作，
 * 免得控制栏收起后什么都按不出来。
 *
 * 每个键还可以有长按的操作（按住约半秒算长按）。键有长按的操作时，按一下要等松开才执行；
 * 按一下是“按住连续执行”的操作（快退快进、调字幕时间）的键没有长按。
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

    /** 按住时连续执行的操作。按一下是这些操作的键没有长按。 */
    val HOLD_ACTIONS: Set<RemoteAction> = setOf(
        RemoteAction.SCRUB_BACK,
        RemoteAction.SCRUB_FORWARD,
        RemoteAction.SUBTITLE_EARLIER,
        RemoteAction.SUBTITLE_LATER,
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

    /** 归系统管、不能设置的键。 */
    fun isReserved(keyCode: Int): Boolean = canonical(keyCode) in RESERVED

    /** 同一个键的不同写法：小键盘的数字当作主键盘的数字，回车当作确认键。 */
    fun canonical(keyCode: Int): Int = when (keyCode) {
        in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 -> keyCode - KeyEvent.KEYCODE_NUMPAD_0 + KeyEvent.KEYCODE_0
        KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> KeyEvent.KEYCODE_DPAD_CENTER
        else -> keyCode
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
            if (action in allowed(key)) result[key] = action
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

    /** [keyCode] 长按能选的操作：没有按住连续执行的操作，数字键才有“跳到几成”，都能设成无操作。 */
    fun longPressActionsFor(keyCode: Int): List<RemoteAction> = RemoteAction.entries.filter { action ->
        when (action) {
            in HOLD_ACTIONS -> false
            RemoteAction.JUMP_BY_DIGIT -> canonical(keyCode) in DIGIT_KEYS
            else -> true
        }
    }

    /** 把 [keys] 按一下都设成 [action] 后要存的部分：和默认一样的不存，不是默认键的无操作也不存。 */
    fun withAction(overrides: Map<Int, String>, keys: Collection<Int>, action: RemoteAction): Map<Int, String> =
        withOverride(overrides, keys, action, DEFAULTS, ::actionsFor)

    /** 把 [keys] 长按都设成 [action] 后要存的部分，规则同 [withAction]。 */
    fun withLongPressAction(longPressOverrides: Map<Int, String>, keys: Collection<Int>, action: RemoteAction): Map<Int, String> =
        withOverride(longPressOverrides, keys, action, LONG_PRESS_DEFAULTS, ::longPressActionsFor)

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
