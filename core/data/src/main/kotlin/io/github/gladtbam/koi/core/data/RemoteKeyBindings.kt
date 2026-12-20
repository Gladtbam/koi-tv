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

    /** 直接后退 10 秒、前进 30 秒，和控制栏上的按钮一样。 */
    SEEK_BACK,
    SEEK_FORWARD,
    PREVIOUS_CHAPTER,
    NEXT_CHAPTER,

    /** 数字键跳到片长的几成：1 是 10%，0 回到开头。只有数字键能选。 */
    JUMP_BY_DIGIT,
    PREVIOUS_EPISODE,
    NEXT_EPISODE,
    SHOW_CONTROLS,
    SUBTITLE_PANEL,
    AUDIO_PANEL,
    QUALITY_PANEL,
    CHAPTER_PANEL,
    PLAYBACK_INFO,

    /** 换到下一条字幕，最后一条之后是关闭字幕。 */
    NEXT_SUBTITLE,

    /** 换到下一条能播放的音轨。 */
    NEXT_AUDIO,
    SUBTITLE_EARLIER,
    SUBTITLE_LATER,
    EXIT,

    /** 不做任何事，按键交给系统。 */
    NONE,
}

/**
 * 遥控器按键和操作的对应。按键用 Android 的按键码（[KeyEvent] 的 KEYCODE_*）。
 *
 * 设置里只存和默认不同的部分，默认的对应就是以前写死的行为。方向键和确认键在控制栏或面板打开时用来移动焦点，
 * 只在控制栏收起时按这里的对应执行，也不能设成无操作，免得控制栏收起后什么都按不出来。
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

    /** 主键盘区的 0–9。小键盘的数字按 [canonical] 当作它们。 */
    val DIGIT_KEYS: List<Int> = (KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9).toList()

    val DEFAULTS: Map<Int, RemoteAction> = buildMap {
        put(KeyEvent.KEYCODE_DPAD_CENTER, RemoteAction.PLAY_PAUSE)
        put(KeyEvent.KEYCODE_DPAD_UP, RemoteAction.SHOW_CONTROLS)
        put(KeyEvent.KEYCODE_DPAD_DOWN, RemoteAction.SUBTITLE_PANEL)
        put(KeyEvent.KEYCODE_DPAD_LEFT, RemoteAction.SCRUB_BACK)
        put(KeyEvent.KEYCODE_DPAD_RIGHT, RemoteAction.SCRUB_FORWARD)
        DIGIT_KEYS.forEach { put(it, RemoteAction.JUMP_BY_DIGIT) }
        put(KeyEvent.KEYCODE_CHANNEL_UP, RemoteAction.NEXT_EPISODE)
        put(KeyEvent.KEYCODE_CHANNEL_DOWN, RemoteAction.PREVIOUS_EPISODE)
        put(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, RemoteAction.PLAY_PAUSE)
        put(KeyEvent.KEYCODE_MEDIA_PLAY, RemoteAction.PLAY)
        put(KeyEvent.KEYCODE_MEDIA_PAUSE, RemoteAction.PAUSE)
        put(KeyEvent.KEYCODE_MEDIA_REWIND, RemoteAction.SCRUB_BACK)
        put(KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, RemoteAction.SCRUB_FORWARD)
        put(KeyEvent.KEYCODE_MEDIA_PREVIOUS, RemoteAction.PREVIOUS_CHAPTER)
        put(KeyEvent.KEYCODE_MEDIA_NEXT, RemoteAction.NEXT_CHAPTER)
        put(KeyEvent.KEYCODE_MEDIA_STOP, RemoteAction.EXIT)
        put(KeyEvent.KEYCODE_INFO, RemoteAction.PLAYBACK_INFO)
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

    /** 设置里存的和默认不同的部分，加上默认的，得出每个键的操作。存的名字认不出来时按默认。无操作的键不在结果里。 */
    fun resolve(overrides: Map<Int, String>): Map<Int, RemoteAction> {
        val result = DEFAULTS.toMutableMap()
        overrides.forEach { (key, name) ->
            val action = RemoteAction.entries.firstOrNull { it.name == name } ?: return@forEach
            if (action in actionsFor(key)) result[key] = action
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

    /** 把 [keys] 都设成 [action] 后要存的部分：和默认一样的不存，不是默认键的无操作也不存。 */
    fun withAction(overrides: Map<Int, String>, keys: Collection<Int>, action: RemoteAction): Map<Int, String> {
        val result = overrides.toMutableMap()
        keys.map(::canonical).forEach { key ->
            if (isReserved(key) || action !in actionsFor(key)) return@forEach
            val default = DEFAULTS[key] ?: RemoteAction.NONE
            if (action == default) result.remove(key) else result[key] = action.name
        }
        return result
    }
}
