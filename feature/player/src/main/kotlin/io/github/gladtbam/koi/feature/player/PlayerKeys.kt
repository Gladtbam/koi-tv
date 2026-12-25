package io.github.gladtbam.koi.feature.player

import android.view.KeyEvent
import androidx.media3.common.Player
import io.github.gladtbam.koi.core.data.KeyBindings
import io.github.gladtbam.koi.core.data.RemoteKeyBindings
import io.github.gladtbam.koi.core.model.RemoteAction
import io.github.gladtbam.koi.core.model.SeekSeconds

/** 显示着片名和简介时，绑定了这些操作的键收起后接着播放。 */
private val RESUME_ACTIONS = setOf(RemoteAction.PLAY_PAUSE, RemoteAction.PLAY)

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

/** 按键直接换了字幕、音轨或者调了字幕时间。[serial] 每次都不同，连按时提示重新计时。 */
internal sealed interface KeyFeedback {
    val serial: Int

    data class Subtitle(val index: Int?, override val serial: Int) : KeyFeedback

    data class Audio(val index: Int, override val serial: Int) : KeyFeedback

    data class SubtitleDelay(override val serial: Int) : KeyFeedback

    data class NightMode(val enabled: Boolean, override val serial: Int) : KeyFeedback
}

/**
 * 播放页上遥控器按键做什么。画面上没有东西时按 [bindings]（设置里的遥控器按键）执行；控制栏、面板打开时
 * 方向键和确认键用来移动焦点，其他键照样按绑定执行。
 */
internal class PlayerKeys(
    private val state: () -> PlayerUiState.Ready,
    private val bindings: () -> KeyBindings,
    private val seekSeconds: () -> SeekSeconds,
    private val player: Player,
    private val actions: PlayerActions,
    private val overlays: PlayerOverlays,
    private val scrubber: Scrubber,
    private val onExit: () -> Unit,
    private val onScreenshot: () -> Unit,
    /** 顶部提示一会儿刚换成了什么。 */
    private val onFeedback: (make: (Int) -> KeyFeedback) -> Unit,
    /** 用数字键输入时间后，焦点到“跳转”按钮上。 */
    private val onTimeTyped: () -> Unit,
) {
    private val tracker = KeyPressTracker()

    /** 这个键松开之前都不再处理：按下时已经用来取消睡眠定时、收起说明，或者执行了长按。 */
    private var swallowed: Int? = null

    /** 按键先到这里，返回 true 表示处理了，不再往下传。 */
    fun onPreviewKey(key: KeyInput): Boolean {
        val state = state()
        val keyCode = key.keyCode
        return when {
            // 睡眠定时快到时按任意键都是“还在看”：取消定时，这个键不再做别的，松开时也收掉
            // 播放出错时不显示提示，按键照常
            state.sleepPromptSeconds != null && state.error == null && key.down -> {
                swallowed = keyCode
                actions.dismissSleepPrompt()
                true
            }
            // 显示着按键说明时，任意键都是看完了；音量键之类照样交给系统
            overlays.keyHelp && state.error == null && key.down && !isSystemKey(keyCode) -> {
                swallowed = keyCode
                closeKeyHelp()
                true
            }
            // 显示着片名和简介时，任意键都先收起：能播放的键接着播放，返回键只收起，其他的打开控制栏
            overlays.pauseInfo && key.down && !isSystemKey(keyCode) -> {
                swallowed = keyCode
                overlays.pauseInfo = false
                if (bindings().press[RemoteKeyBindings.canonical(keyCode)] in RESUME_ACTIONS) actions.play()
                overlays.controls = keyCode != KeyEvent.KEYCODE_BACK
                true
            }
            // 一直按着也不当作快进
            swallowed == keyCode && (!key.down || key.repeatCount > 0) -> {
                if (!key.down) swallowed = null
                true
            }
            // 面板和控制栏都在能获得焦点的容器里。Compose 把返回键当作“焦点移出这一组”，
            // 焦点在面板里时第一次返回只会把焦点交给这个容器，BackHandler 收不到，所以先在这里接住
            keyCode == KeyEvent.KEYCODE_BACK -> {
                if (!key.down && !key.canceled) onBack()
                true
            }
            else -> state.error == null && (onFrameStepKey(key) || onTimeKey(key) || onBoundKey(key))
        }
    }

    /** 控制栏、面板里都没人要的方向键和确认键：画面上没有东西时按绑定执行。 */
    fun onKey(key: KeyInput): Boolean {
        val keyCode = RemoteKeyBindings.canonical(key.keyCode)
        if (!RemoteKeyBindings.isNavigation(keyCode)) return false
        if (!key.down && tracker.isPending(keyCode)) return dispatch(keyCode, key)
        if (overlays.takesFocus || state().error != null) return false
        val prompt = overlays.skipPrompt
        if (prompt != null && keyCode == RemoteKeyBindings.CONFIRM) {
            if (key.isFirstDown) {
                tracker.cancel()
                actions.skip(prompt)
                overlays.clearSegment()
            }
            return true
        }
        return dispatch(keyCode, key)
    }

    /** 返回：从最上面的开始一层层收起，都收起了再按两次退出。 */
    fun onBack() {
        val state = state()
        when {
            state.error != null -> onExit()
            // Android 16 起返回键可能不当作按键发来，直接调到这里
            state.sleepPromptSeconds != null -> actions.dismissSleepPrompt()
            overlays.keyHelp -> closeKeyHelp()
            overlays.pauseInfo -> overlays.pauseInfo = false
            overlays.panel != null -> overlays.panel = overlays.panel?.parent
            overlays.info -> overlays.info = false
            overlays.frameStep -> overlays.frameStep = false
            scrubber.target != null -> scrubber.cancel()
            overlays.controls && overlays.row != null -> overlays.row = null
            overlays.controls -> overlays.controls = false
            state.autoSkipped != null -> actions.undoAutoSkip()
            overlays.skipPrompt != null -> overlays.skipPrompt = null
            overlays.exitArmed -> onExit()
            else -> overlays.exitArmed = true
        }
    }

    fun closeKeyHelp() {
        if (!overlays.keyHelp) return
        overlays.keyHelp = false
        actions.closeKeyHelp()
    }

    /** 快进或快退一步，打开控制栏看得到到了哪里。 */
    fun scrub(forward: Boolean, repeatCount: Int) {
        if (scrubber.step(forward, repeatCount, seekSeconds().stepMillis)) overlays.controls = true
    }

    /** 音量键这类归系统管的键；返回键虽然也归系统，这里要自己处理。 */
    private fun isSystemKey(keyCode: Int): Boolean = keyCode != KeyEvent.KEYCODE_BACK && RemoteKeyBindings.isReserved(keyCode)

    /** 逐帧看时左右键走一帧，确认键接着播放，上下键没有用；别的键照常。没在逐帧看、不是这些键时返回 false。 */
    private fun onFrameStepKey(key: KeyInput): Boolean {
        if (!overlays.frameStep || !RemoteKeyBindings.isNavigation(key.keyCode)) return false
        when (RemoteKeyBindings.canonical(key.keyCode)) {
            KeyEvent.KEYCODE_DPAD_LEFT -> if (key.down) actions.stepFrame(forward = false, held = !key.isFirstDown)
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (key.down) actions.stepFrame(forward = true, held = !key.isFirstDown)
            RemoteKeyBindings.CONFIRM -> if (key.isFirstDown) {
                swallowed = key.keyCode
                overlays.frameStep = false
                actions.play()
            }
        }
        return true
    }

    /** 跳到指定时间的面板打开时，数字键和退格键用来输入，不按绑定执行。不是这些键时返回 false。 */
    private fun onTimeKey(key: KeyInput): Boolean {
        val digit = RemoteKeyBindings.digit(key.keyCode)
        if (overlays.panel != SidePanel.JumpToTime || (digit == null && key.keyCode != KeyEvent.KEYCODE_DEL)) return false
        if (key.isFirstDown) {
            overlays.typedTime = if (digit == null) TimeEntry.delete(overlays.typedTime) else TimeEntry.add(overlays.typedTime, digit)
            onTimeTyped()
        }
        return true
    }

    /** 方向键和确认键以外的键：控制栏、面板打开时也按绑定执行。方向键和确认键在 [onKey] 里处理。 */
    private fun onBoundKey(key: KeyInput): Boolean {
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

    /** 现在做不了的操作（比如没有章节时跳章节）不处理，按键交给系统。 */
    private fun canPerform(action: RemoteAction): Boolean {
        val state = state()
        return when (action) {
            RemoteAction.PREVIOUS_CHAPTER, RemoteAction.NEXT_CHAPTER, RemoteAction.CHAPTER_PANEL -> state.chapters.isNotEmpty()
            RemoteAction.QUALITY_PANEL -> state.canPickQuality
            RemoteAction.NEXT_SUBTITLE -> state.subtitleOptions.any { it.available }
            RemoteAction.NEXT_AUDIO -> TrackCycling.nextAudio(state.audioOptions, state.selectedAudio) != null
            RemoteAction.SUBTITLE_EARLIER, RemoteAction.SUBTITLE_LATER,
            RemoteAction.PREVIOUS_SUBTITLE_LINE, RemoteAction.NEXT_SUBTITLE_LINE,
            -> state.selectedSubtitle != null
            RemoteAction.NONE -> false
            else -> true
        }
    }

    /**
     * 执行按键 [keyCode] 绑定的 [action]。[repeatCount] 是按住时的第几次重复：快退快进、逐帧和调字幕时间按住会连续执行，
     * 其他的按住只算一次。现在做不了时返回 false，按键交给系统。
     */
    private fun perform(action: RemoteAction, keyCode: Int, repeatCount: Int): Boolean {
        if (!canPerform(action)) return false
        when (action) {
            RemoteAction.SCRUB_BACK -> scrub(forward = false, repeatCount)
            RemoteAction.SCRUB_FORWARD -> scrub(forward = true, repeatCount)
            RemoteAction.FRAME_BACK, RemoteAction.FRAME_FORWARD -> {
                if (!overlays.frameStep && repeatCount == 0 && actions.openFrameStep()) overlays.openFrameStep()
                if (overlays.frameStep) actions.stepFrame(forward = action == RemoteAction.FRAME_FORWARD, held = repeatCount > 0)
            }
            RemoteAction.SUBTITLE_EARLIER, RemoteAction.SUBTITLE_LATER -> {
                val direction = if (action == RemoteAction.SUBTITLE_LATER) 1 else -1
                actions.updateSubtitleDelay { it + direction * subtitleDelayStep(repeatCount) }
                onFeedback { KeyFeedback.SubtitleDelay(it) }
            }
            else -> if (repeatCount == 0) performOnce(action, keyCode)
        }
        return true
    }

    private fun performOnce(action: RemoteAction, keyCode: Int) {
        val state = state()
        when (action) {
            RemoteAction.PLAY_PAUSE -> showingControls { actions.togglePlay() }
            RemoteAction.PLAY -> showingControls { actions.play() }
            RemoteAction.PAUSE -> showingControls { actions.pause() }
            RemoteAction.SEEK_BACK -> showingControls { scrubber.seekBy(forward = false, seekSeconds().backMillis) }
            RemoteAction.SEEK_FORWARD -> showingControls { scrubber.seekBy(forward = true, seekSeconds().forwardMillis) }
            RemoteAction.PREVIOUS_CHAPTER -> chapterStart(forward = false)?.let(scrubber::seekTo)
            RemoteAction.NEXT_CHAPTER -> chapterStart(forward = true)?.let(scrubber::seekTo)
            RemoteAction.CHAPTER_OR_BIG_STEP_BACK -> chapterOrBigStep(forward = false)
            RemoteAction.CHAPTER_OR_BIG_STEP_FORWARD -> chapterOrBigStep(forward = true)
            RemoteAction.JUMP_BY_DIGIT ->
                RemoteKeyBindings.digit(keyCode)?.let { RemoteKeys.seekTarget(player.duration, it) }
                    ?.let { showingControls { scrubber.seekTo(it) } }
            RemoteAction.JUMP_TO_TIME -> {
                overlays.openPanel(SidePanel.JumpToTime)
                // 用数字键打开时，按下的那个数字就是输入的第一位
                RemoteKeyBindings.digit(keyCode)?.let { overlays.typedTime = TimeEntry.add("", it) }
            }
            RemoteAction.PREVIOUS_EPISODE -> actions.playPreviousEpisode()
            RemoteAction.NEXT_EPISODE -> actions.playNextEpisode()
            RemoteAction.SHOW_CONTROLS -> overlays.openControls()
            RemoteAction.SUBTITLE_PANEL -> overlays.openPanel(SidePanel.Subtitles)
            RemoteAction.AUDIO_PANEL -> overlays.openPanel(SidePanel.Audio)
            RemoteAction.QUALITY_PANEL -> overlays.openPanel(SidePanel.Quality)
            RemoteAction.SPEED_PANEL -> overlays.openPanel(SidePanel.Speed)
            RemoteAction.PICTURE_SIZE_PANEL -> overlays.openPanel(SidePanel.Picture)
            RemoteAction.SLEEP_TIMER_PANEL -> overlays.openPanel(SidePanel.SleepTimer)
            RemoteAction.CHAPTER_PANEL -> overlays.openRow(OsdRow.CHAPTERS)
            RemoteAction.PLAYBACK_INFO -> if (overlays.info) overlays.info = false else overlays.openInfo()
            RemoteAction.TOGGLE_NIGHT_MODE -> {
                val enabled = !state.nightMode
                actions.setNightMode(enabled)
                onFeedback { KeyFeedback.NightMode(enabled, it) }
            }
            RemoteAction.NEXT_SUBTITLE -> {
                val next = TrackCycling.nextSubtitle(state.subtitleOptions, state.selectedSubtitle)
                actions.selectSubtitle(next)
                onFeedback { KeyFeedback.Subtitle(next, it) }
            }
            RemoteAction.NEXT_AUDIO -> TrackCycling.nextAudio(state.audioOptions, state.selectedAudio)?.let { next ->
                actions.selectAudio(next)
                onFeedback { KeyFeedback.Audio(next, it) }
            }
            RemoteAction.PREVIOUS_SUBTITLE_LINE, RemoteAction.NEXT_SUBTITLE_LINE -> {
                // 不打开控制栏，免得挡住要看的字幕
                scrubber.cancel()
                actions.seekToSubtitleLine(next = action == RemoteAction.NEXT_SUBTITLE_LINE)
            }
            RemoteAction.SCREENSHOT -> onScreenshot()
            RemoteAction.CHILD_LOCK -> actions.lockForChild()
            RemoteAction.EXIT -> onExit()
            // 按住会连续执行的，在 perform 里处理
            RemoteAction.SCRUB_BACK, RemoteAction.SCRUB_FORWARD,
            RemoteAction.FRAME_BACK, RemoteAction.FRAME_FORWARD,
            RemoteAction.SUBTITLE_EARLIER, RemoteAction.SUBTITLE_LATER,
            RemoteAction.NONE,
            -> Unit
        }
    }

    private inline fun showingControls(action: () -> Unit) {
        action()
        overlays.controls = true
    }

    /** 上一章或下一章（[forward]）从哪开始；没有时为 null。 */
    private fun chapterStart(forward: Boolean): Long? {
        val chapters = state().chapters
        val position = player.currentPosition
        return (if (forward) Chapters.next(chapters, position) else Chapters.previous(chapters, position))?.startMillis
    }

    /**
     * 上下键（Kodi 的 ChapterOrBigStep）：有两个以上章节、前后还有章节时跳到上一章、下一章，
     * 否则后退、前进一大步。都打开控制栏，看得到跳到了哪里。
     */
    private fun chapterOrBigStep(forward: Boolean) = showingControls {
        val chapter = if (state().chapters.size > 1) chapterStart(forward) else null
        if (chapter != null) scrubber.seekTo(chapter) else scrubber.bigStep(forward)
    }
}
