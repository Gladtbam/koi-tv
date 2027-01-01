package io.github.gladtbam.koi.feature.player

import android.view.KeyEvent
import androidx.media3.common.Player
import io.github.gladtbam.koi.core.data.KeyBindings
import io.github.gladtbam.koi.core.data.RemoteKeyBindings
import io.github.gladtbam.koi.core.model.RemoteAction
import io.github.gladtbam.koi.core.model.SeekSeconds

/** 普通播放页和投屏都有的状态，共用的按键、控制栏和提示只看这些。 */
interface PlaybackStatus {
    val isPlaying: Boolean

    /** 没暂停：正在播放，或者在缓冲、缓冲好了就播。播放按钮按它显示，按下去做的也是这个。 */
    val wantsToPlay: Boolean
    val isBuffering: Boolean
    val audioOptions: List<AudioOption>
    val subtitleOptions: List<SubtitleOption>

    /** 当前音轨的序号；播放器还没选好时为 null。 */
    val selectedAudio: Int?

    /** 当前字幕的序号；null 表示没有显示字幕。 */
    val selectedSubtitle: Int?
    val nightMode: Boolean

    /** 播放中出错；可以从出错的位置重试。 */
    val error: PlayerError?
}

/** 普通播放页和投屏都能做的操作。 */
interface PlaybackActions {
    // 跟着一起看的组时，播放、暂停、跳转由组让大家一起执行，所以都经过这里，不直接操作播放器

    fun play()

    fun pause()

    fun togglePlay()

    fun seekTo(positionMillis: Long)

    /** 选了的音轨。要请服务器转的，换好之前 [PlaybackStatus.selectedAudio] 还是原来那条，这里已经是新选的。 */
    val chosenAudio: Int?

    fun selectAudio(index: Int)

    /** [index] 为 null 时关闭字幕。 */
    fun selectSubtitle(index: Int?)

    /** 用一个键关掉了哪条字幕。 */
    val subtitleToggle: SubtitleToggle

    fun setNightMode(enabled: Boolean)

    /** 出错后重试。 */
    fun retry()
}

/** 遥控器的一次按下（[down]）或松开。[repeatCount] 是按住时的第几次重复。 */
internal data class KeyInput(
    val keyCode: Int,
    val down: Boolean,
    val repeatCount: Int = 0,
    /** 系统取消了这次按键，松开时不算按了一下。 */
    val canceled: Boolean = false,
) {
    val isFirstDown: Boolean get() = down && repeatCount == 0
}

/** 按键直接换了字幕、音轨或者调了什么，顶部提示一会儿。[serial] 每次都不同，连按时提示重新计时。 */
internal sealed interface KeyFeedback {
    val serial: Int

    data class Subtitle(val index: Int?, override val serial: Int) : KeyFeedback

    data class Audio(val index: Int, override val serial: Int) : KeyFeedback

    data class SubtitleDelay(override val serial: Int) : KeyFeedback

    data class NightMode(val enabled: Boolean, override val serial: Int) : KeyFeedback
}

/**
 * 遥控器按键里普通播放页（[PlayerKeys]）和投屏（CastKeys）一样的部分。画面上没有东西时按 [bindings]（设置里的遥控器按键）执行；
 * 控制栏、面板打开时方向键和确认键用来移动焦点，其他键照样按绑定执行。
 */
internal abstract class PlaybackKeys(
    private val status: () -> PlaybackStatus,
    protected val bindings: () -> KeyBindings,
    private val seekSeconds: () -> SeekSeconds,
    private val player: Player,
    private val actions: PlaybackActions,
    protected val overlays: PlayerOverlays,
    protected val scrubber: Scrubber,
    protected val onExit: () -> Unit,
    /** 顶部提示一会儿刚换成了什么。 */
    private val onFeedback: (make: (serial: Int) -> KeyFeedback) -> Unit,
) {
    private val tracker = KeyPressTracker()

    /** 这个键松开之前都不再处理：按下时已经用来做了别的，或者执行了长按。 */
    protected var swallowed: Int? = null

    // ---- 每个播放页自己的 ----

    /** 返回：从最上面的开始一层层收起，都收起了再按两次退出。 */
    abstract fun onBack()

    /** 现在做不了的操作（比如没有章节时跳章节）不处理，按键交给系统。 */
    protected abstract fun canPerform(action: RemoteAction): Boolean

    /** 按住会连续执行的 [action]，[repeatCount] 是第几次重复；不是这类操作时返回 false。 */
    protected open fun performHeld(action: RemoteAction, repeatCount: Int): Boolean = false

    /** 只有这个播放页有的 [action]，绑在按键 [keyCode] 上；按住只算一次。 */
    protected open fun performOnce(action: RemoteAction, keyCode: Int) = Unit

    /** 同时显示的第二条字幕，投屏没有。 */
    protected open val secondarySubtitle: Int? get() = null

    protected open fun showSecondarySubtitle(index: Int) = Unit

    /** 显示着跳过片头这类提示时确认键先归它，处理了返回 true。 */
    protected open fun onConfirm(key: KeyInput): Boolean = false

    /** 有两个以上章节时，上一章或下一章（[forward]）从哪开始；没有时为 null。 */
    protected open fun nearbyChapter(forward: Boolean): Long? = null

    /** 用鼠标或手指点了没有按钮的地方：有东西盖着画面就收起，没有就打开控制栏。 */
    open fun onTap() = when {
        status().error != null -> Unit
        overlays.panel != null || overlays.info -> {
            overlays.panel = null
            overlays.info = false
        }
        overlays.controls -> overlays.controls = false
        else -> overlays.openControls()
    }

    // ---- 按键怎么走 ----

    /** 按键先到这里，返回 true 表示处理了，不再往下传。 */
    open fun onPreviewKey(key: KeyInput): Boolean = when {
        // 一直按着也不当作快进
        swallowed == key.keyCode && (!key.down || key.repeatCount > 0) -> {
            if (!key.down) swallowed = null
            true
        }
        // 面板和控制栏都在能获得焦点的容器里。Compose 把返回键当作“焦点移出这一组”，
        // 焦点在面板里时第一次返回只会把焦点交给这个容器，BackHandler 收不到，所以先在这里接住
        key.keyCode == KeyEvent.KEYCODE_BACK -> {
            if (!key.down && !key.canceled) onBack()
            true
        }
        else -> status().error == null && onBoundKey(key)
    }

    /** 控制栏、面板里都没人要的方向键和确认键：画面上没有东西时按绑定执行。 */
    fun onKey(key: KeyInput): Boolean {
        val keyCode = RemoteKeyBindings.canonical(key.keyCode)
        if (!RemoteKeyBindings.isNavigation(keyCode)) return false
        if (!key.down && tracker.isPending(keyCode)) return dispatch(keyCode, key)
        if (overlays.takesFocus || status().error != null) return false
        if (keyCode == RemoteKeyBindings.CONFIRM && onConfirm(key)) return true
        return dispatch(keyCode, key)
    }

    /** 快进或快退一步，打开控制栏看得到到了哪里。 */
    fun scrub(forward: Boolean, repeatCount: Int) {
        if (scrubber.step(forward, repeatCount, seekSeconds().stepMillis)) overlays.controls = true
    }

    /** 按下的键已经做了别的，不再等它算按一下还是长按。 */
    protected fun cancelPress() = tracker.cancel()

    /** 方向键和确认键以外的键：控制栏、面板打开时也按绑定执行。方向键和确认键在 [onKey] 里处理。 */
    protected open fun onBoundKey(key: KeyInput): Boolean {
        val keyCode = RemoteKeyBindings.canonical(key.keyCode)
        if (RemoteKeyBindings.isNavigation(keyCode)) return false
        // 没用上的媒体键不交给系统：系统会转给正在播放的 Koi，设成“无”的键又变成播放/暂停、换集
        return dispatch(keyCode, key) || RemoteKeyBindings.isMediaKey(keyCode)
    }

    /**
     * 按设置里的对应处理 [keyCode] 的一个事件，按一下和长按的区分见 [KeyPressTracker]。
     * 返回 false 表示这个键没有对应或者现在做不了，交给系统。
     */
    private fun dispatch(keyCode: Int, key: KeyInput): Boolean {
        val press = bindings().press[keyCode]
        val longPress = bindings().longPress[keyCode]
        if (press == null && longPress == null) return false
        if (key.down) {
            return when (tracker.onDown(keyCode, key.repeatCount, hasLongPress = longPress != null)) {
                KeyPressTracker.Outcome.PRESS_NOW -> press != null && perform(press, keyCode, key.repeatCount)
                KeyPressTracker.Outcome.LONG_PRESS -> {
                    // 打开了面板时，松开的那一下不能算按了面板里的按钮
                    swallowed = key.keyCode
                    tracker.cancel()
                    longPress?.let { perform(it, keyCode, repeatCount = 0) }
                    true
                }
                else -> true
            }
        }
        return when (tracker.onUp(keyCode)) {
            KeyPressTracker.Outcome.PRESS -> {
                press?.let { perform(it, keyCode, repeatCount = 0) }
                true
            }
            KeyPressTracker.Outcome.IGNORE -> press != null && canPerform(press)
            else -> true
        }
    }

    /** 现在做不了时返回 false，按键交给系统。 */
    private fun perform(action: RemoteAction, keyCode: Int, repeatCount: Int): Boolean {
        if (!canPerform(action)) return false
        when (action) {
            RemoteAction.SCRUB_BACK -> scrub(forward = false, repeatCount)
            RemoteAction.SCRUB_FORWARD -> scrub(forward = true, repeatCount)
            else -> if (!performHeld(action, repeatCount) && repeatCount == 0 && !performShared(action, keyCode)) {
                performOnce(
                    action,
                    keyCode,
                )
            }
        }
        return true
    }

    /** 执行两边都有的 [action]；不是这里的返回 false。 */
    private fun performShared(action: RemoteAction, keyCode: Int): Boolean {
        val status = status()
        when (action) {
            RemoteAction.PLAY_PAUSE -> showingControls { actions.togglePlay() }
            RemoteAction.PLAY -> showingControls { actions.play() }
            RemoteAction.PAUSE -> showingControls { actions.pause() }
            RemoteAction.SEEK_BACK -> showingControls { scrubber.seekBy(forward = false, seekSeconds().backMillis) }
            RemoteAction.SEEK_FORWARD -> showingControls {
                scrubber.seekBy(forward = true, seekSeconds().forwardMillis)
            }
            RemoteAction.CHAPTER_OR_BIG_STEP_BACK -> chapterOrBigStep(forward = false)
            RemoteAction.CHAPTER_OR_BIG_STEP_FORWARD -> chapterOrBigStep(forward = true)
            RemoteAction.JUMP_BY_DIGIT ->
                RemoteKeyBindings.digit(keyCode)?.let { RemoteKeys.seekTarget(player.duration, it) }
                    ?.let { showingControls { scrubber.seekTo(it) } }
            RemoteAction.SHOW_CONTROLS -> overlays.openControls()
            RemoteAction.SUBTITLE_PANEL -> overlays.openPanel(SidePanel.Subtitles)
            RemoteAction.AUDIO_PANEL -> overlays.openPanel(SidePanel.Audio)
            RemoteAction.TOGGLE_NIGHT_MODE -> {
                val enabled = !status.nightMode
                actions.setNightMode(enabled)
                onFeedback { KeyFeedback.NightMode(enabled, it) }
            }
            RemoteAction.NEXT_SUBTITLE -> {
                val next = TrackCycling.nextSubtitle(status.subtitleOptions, status.selectedSubtitle)
                actions.selectSubtitle(next)
                onFeedback { KeyFeedback.Subtitle(next, it) }
            }
            RemoteAction.TOGGLE_SUBTITLES -> {
                val shown =
                    actions.subtitleToggle.press(status.subtitleOptions, status.selectedSubtitle, secondarySubtitle)
                actions.selectSubtitle(shown.primary)
                shown.secondary?.let(::showSecondarySubtitle)
                onFeedback { KeyFeedback.Subtitle(shown.primary, it) }
            }
            RemoteAction.NEXT_AUDIO -> TrackCycling.nextAudio(status.audioOptions, actions.chosenAudio)?.let { next ->
                actions.selectAudio(next)
                onFeedback { KeyFeedback.Audio(next, it) }
            }
            RemoteAction.EXIT -> onExit()
            else -> return false
        }
        return true
    }

    private inline fun showingControls(action: () -> Unit) {
        action()
        overlays.controls = true
    }

    /**
     * 上下键（Kodi 的 ChapterOrBigStep）：前后还有章节时跳到上一章、下一章，否则后退、前进一大步。
     * 都打开控制栏，看得到跳到了哪里。
     */
    private fun chapterOrBigStep(forward: Boolean) = showingControls {
        val chapter = nearbyChapter(forward)
        if (chapter != null) scrubber.seekTo(chapter) else scrubber.bigStep(forward)
    }
}
