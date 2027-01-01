package io.github.gladtbam.koi.feature.player

import android.view.KeyEvent
import androidx.media3.common.Player
import io.github.gladtbam.koi.core.data.KeyBindings
import io.github.gladtbam.koi.core.data.RemoteKeyBindings
import io.github.gladtbam.koi.core.model.RemoteAction
import io.github.gladtbam.koi.core.model.SeekSeconds

/** 显示着片名和简介时，绑定了这些操作的键收起后接着播放。 */
private val RESUME_ACTIONS = setOf(RemoteAction.PLAY_PAUSE, RemoteAction.PLAY)

/** 普通播放页上遥控器按键做什么，共用的部分见 [PlaybackKeys]。 */
internal class PlayerKeys(
    private val state: () -> PlayerUiState.Ready,
    bindings: () -> KeyBindings,
    /** 简洁界面，控制栏下面没有章节那一排。 */
    private val simple: () -> Boolean,
    seekSeconds: () -> SeekSeconds,
    private val player: Player,
    private val actions: PlayerActions,
    overlays: PlayerOverlays,
    scrubber: Scrubber,
    onExit: () -> Unit,
    /** 截图，参数为 false 时一定不带字幕。 */
    private val onScreenshot: (subtitles: Boolean) -> Unit,
    private val onFeedback: (make: (serial: Int) -> KeyFeedback) -> Unit,
    /** 用数字键输入时间后，焦点到“跳转”按钮上。 */
    private val onTimeTyped: () -> Unit,
) : PlaybackKeys(state, bindings, seekSeconds, player, actions, overlays, scrubber, onExit, onFeedback) {

    /** 正按着它加速播放。 */
    private var fastKey: Int? = null

    override fun onPreviewKey(key: KeyInput): Boolean {
        val state = state()
        val keyCode = key.keyCode
        // 松开了，或者又按了别的键：不再加速。这个键照常往下处理
        if (fastKey != null && (key.isFirstDown || (!key.down && RemoteKeyBindings.canonical(keyCode) == fastKey))) {
            fastKey = null
            actions.speed.holdFast(false)
        }
        return when {
            // 睡眠定时快到时按任意键都是“还在看”：取消定时，这个键不再做别的，松开时也收掉
            // 播放出错时不显示提示，按键照常
            state.sleepPromptSeconds != null && state.error == null && key.down -> {
                swallowed = keyCode
                actions.sleep.dismissPrompt()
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
            else -> super.onPreviewKey(key)
        }
    }

    override fun onBoundKey(key: KeyInput): Boolean = onFrameStepKey(key) || onTimeKey(key) || super.onBoundKey(key)

    override fun onConfirm(key: KeyInput): Boolean {
        if (!showsPrompt) return false
        if (key.isFirstDown) {
            cancelPress()
            acceptPrompt()
        }
        return true
    }

    override fun onBack() {
        val state = state()
        when {
            state.error != null -> onExit()
            // Android 16 起返回键可能不当作按键发来，直接调到这里
            state.sleepPromptSeconds != null -> actions.sleep.dismissPrompt()
            overlays.keyHelp -> closeKeyHelp()
            overlays.pauseInfo -> overlays.pauseInfo = false
            overlays.panel != null -> overlays.panel = overlays.panel?.parent
            overlays.info -> overlays.info = false
            overlays.frameStep -> overlays.frameStep = false
            scrubber.target != null -> scrubber.cancel()
            overlays.controls && overlays.row != null -> overlays.row = null
            overlays.controls -> overlays.controls = false
            state.autoSkipped != null -> actions.skipping.undo()
            CornerPrompt.JUMP_BACK in cornerPrompts(state, overlays) -> actions.jumps.goBack()
            overlays.skipPrompt != null -> overlays.skipPrompt = null
            state.subtitleOffer != null -> actions.subtitleOffers.dismiss()
            overlays.exitArmed -> onExit()
            else -> overlays.exitArmed = true
        }
    }

    override fun onTap() {
        val state = state()
        when {
            state.error != null -> Unit
            state.sleepPromptSeconds != null -> actions.sleep.dismissPrompt()
            overlays.keyHelp -> closeKeyHelp()
            overlays.pauseInfo -> {
                overlays.pauseInfo = false
                overlays.controls = true
            }
            else -> super.onTap()
        }
    }

    /** 用鼠标或手指点了右下角的 [prompt]：没跳过的跳过，已经自动跳过的、跳远了的退回去。 */
    fun onPromptTap(prompt: CornerPrompt) = when (prompt) {
        CornerPrompt.AUTO_SKIPPED -> actions.skipping.undo()
        CornerPrompt.JUMP_BACK -> actions.jumps.goBack()
        CornerPrompt.SKIP, CornerPrompt.ALIGN_SUBTITLES -> acceptPrompt()
    }

    /** 右下角有按确认键的提示：跳过片段，或者对齐字幕。 */
    private val showsPrompt: Boolean get() = overlays.skipPrompt != null ||
        CornerPrompt.ALIGN_SUBTITLES in cornerPrompts(state(), overlays)

    /** 照右下角的提示做，两个都有时先跳过，画面上显示的也是它。 */
    private fun acceptPrompt() {
        val segment = overlays.skipPrompt
        if (segment != null) {
            actions.skipping.skip(segment)
            overlays.clearSegment()
        } else {
            actions.subtitleOffers.accept()
        }
    }

    fun closeKeyHelp() {
        if (!overlays.keyHelp) return
        overlays.keyHelp = false
        actions.keyHelp.close()
    }

    /** 音量键这类归系统管的键；返回键虽然也归系统，这里要自己处理。 */
    private fun isSystemKey(keyCode: Int): Boolean =
        keyCode != KeyEvent.KEYCODE_BACK && RemoteKeyBindings.isReserved(keyCode)

    /** 逐帧看时左右键走一帧，确认键接着播放，上下键没有用；别的键照常。没在逐帧看、不是这些键时返回 false。 */
    private fun onFrameStepKey(key: KeyInput): Boolean {
        if (!overlays.frameStep || !RemoteKeyBindings.isNavigation(key.keyCode)) return false
        when (RemoteKeyBindings.canonical(key.keyCode)) {
            KeyEvent.KEYCODE_DPAD_LEFT -> if (key.down) actions.frames.step(forward = false, held = !key.isFirstDown)
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (key.down) actions.frames.step(forward = true, held = !key.isFirstDown)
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
        if (overlays.panel != SidePanel.JumpToTime ||
            (digit == null && key.keyCode != KeyEvent.KEYCODE_DEL)
        ) {
            return false
        }
        if (key.isFirstDown) {
            overlays.typedTime = if (digit == null) {
                TimeEntry.delete(overlays.typedTime)
            } else {
                TimeEntry.add(
                    overlays.typedTime,
                    digit,
                )
            }
            onTimeTyped()
        }
        return true
    }

    override val secondarySubtitle: Int? get() = state().selectedSecondarySubtitle

    override fun showSecondarySubtitle(index: Int) = actions.subtitles.selectSecondary(index)

    override fun canPerform(action: RemoteAction): Boolean {
        val state = state()
        return when (action) {
            RemoteAction.PREVIOUS_CHAPTER, RemoteAction.NEXT_CHAPTER -> state.chapters.isNotEmpty()
            RemoteAction.CHAPTER_PANEL -> state.chapters.isNotEmpty() && !simple()
            RemoteAction.QUALITY_PANEL -> state.canPickQuality
            RemoteAction.NEXT_SUBTITLE, RemoteAction.TOGGLE_SUBTITLES -> state.subtitleOptions.any { it.available }
            RemoteAction.NEXT_AUDIO -> TrackCycling.nextAudio(state.audioOptions, state.selectedAudio) != null
            RemoteAction.SUBTITLE_EARLIER, RemoteAction.SUBTITLE_LATER,
            RemoteAction.PREVIOUS_SUBTITLE_LINE, RemoteAction.NEXT_SUBTITLE_LINE,
            -> state.selectedSubtitle != null
            RemoteAction.FAST_WHILE_HELD -> state.wantsToPlay && !overlays.frameStep
            RemoteAction.JUMP_BACK -> state.jumpedFrom != null
            RemoteAction.NONE -> false
            else -> true
        }
    }

    override fun performHeld(action: RemoteAction, repeatCount: Int): Boolean {
        when (action) {
            RemoteAction.FRAME_BACK, RemoteAction.FRAME_FORWARD -> {
                if (!overlays.frameStep && repeatCount == 0 && actions.frames.open()) overlays.openFrameStep()
                if (overlays.frameStep) {
                    actions.frames.step(
                        forward = action == RemoteAction.FRAME_FORWARD,
                        held = repeatCount > 0,
                    )
                }
            }
            RemoteAction.SUBTITLE_EARLIER, RemoteAction.SUBTITLE_LATER -> {
                val direction = if (action == RemoteAction.SUBTITLE_LATER) 1 else -1
                actions.subtitles.updateDelay { it + direction * subtitleDelayStep(repeatCount) }
                onFeedback { KeyFeedback.SubtitleDelay(it) }
            }
            else -> return false
        }
        return true
    }

    override fun performOnce(action: RemoteAction, keyCode: Int) {
        when (action) {
            RemoteAction.PREVIOUS_CHAPTER -> chapterStart(forward = false)?.let(scrubber::seekTo)
            RemoteAction.NEXT_CHAPTER -> chapterStart(forward = true)?.let(scrubber::seekTo)
            RemoteAction.JUMP_TO_TIME -> {
                overlays.openPanel(SidePanel.JumpToTime)
                // 用数字键打开时，按下的那个数字就是输入的第一位
                RemoteKeyBindings.digit(keyCode)?.let { overlays.typedTime = TimeEntry.add("", it) }
            }
            RemoteAction.JUMP_BACK -> {
                scrubber.cancel()
                actions.jumps.goBack()
                overlays.controls = true
            }
            RemoteAction.PREVIOUS_EPISODE -> actions.playPreviousEpisode()
            RemoteAction.NEXT_EPISODE -> actions.playNextEpisode()
            RemoteAction.QUALITY_PANEL -> overlays.openPanel(SidePanel.Quality)
            RemoteAction.SPEED_PANEL -> overlays.openPanel(SidePanel.Speed)
            RemoteAction.PICTURE_SIZE_PANEL -> overlays.openPanel(SidePanel.Picture)
            RemoteAction.SLEEP_TIMER_PANEL -> overlays.openPanel(SidePanel.SleepTimer)
            RemoteAction.CHAPTER_PANEL -> overlays.openRow(OsdRow.CHAPTERS)
            RemoteAction.PLAYBACK_INFO -> if (overlays.info) overlays.info = false else overlays.openInfo()
            RemoteAction.PREVIOUS_SUBTITLE_LINE, RemoteAction.NEXT_SUBTITLE_LINE -> {
                // 不打开控制栏，免得挡住要看的字幕
                scrubber.cancel()
                actions.subtitles.seekToLine(next = action == RemoteAction.NEXT_SUBTITLE_LINE)
            }
            RemoteAction.FAST_WHILE_HELD -> {
                fastKey = keyCode
                actions.speed.holdFast(true)
            }
            RemoteAction.TOGGLE_FAVORITE -> actions.favorites.toggle()
            RemoteAction.SCREENSHOT -> onScreenshot(true)
            RemoteAction.SCREENSHOT_WITHOUT_SUBTITLES -> onScreenshot(false)
            RemoteAction.CHILD_LOCK -> actions.lockForChild()
            // 按住会连续执行的，见 performHeld
            RemoteAction.FRAME_BACK, RemoteAction.FRAME_FORWARD,
            RemoteAction.SUBTITLE_EARLIER, RemoteAction.SUBTITLE_LATER,
            // 投屏也有的，见 PlaybackKeys
            RemoteAction.SCRUB_BACK, RemoteAction.SCRUB_FORWARD,
            RemoteAction.PLAY_PAUSE, RemoteAction.PLAY, RemoteAction.PAUSE,
            RemoteAction.SEEK_BACK, RemoteAction.SEEK_FORWARD,
            RemoteAction.CHAPTER_OR_BIG_STEP_BACK, RemoteAction.CHAPTER_OR_BIG_STEP_FORWARD, RemoteAction.JUMP_BY_DIGIT,
            RemoteAction.SHOW_CONTROLS, RemoteAction.SUBTITLE_PANEL, RemoteAction.AUDIO_PANEL,
            RemoteAction.NEXT_SUBTITLE, RemoteAction.TOGGLE_SUBTITLES, RemoteAction.NEXT_AUDIO,
            RemoteAction.TOGGLE_NIGHT_MODE,
            RemoteAction.EXIT, RemoteAction.NONE,
            -> Unit
        }
    }

    /** 上一章或下一章（[forward]）从哪开始；没有时为 null。 */
    private fun chapterStart(forward: Boolean): Long? {
        val chapters = state().chapters
        val position = player.currentPosition
        return (if (forward) Chapters.next(chapters, position) else Chapters.previous(chapters, position))?.startMillis
    }

    override fun nearbyChapter(forward: Boolean): Long? = if (state().chapters.size > 1) chapterStart(forward) else null
}
