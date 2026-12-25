package io.github.gladtbam.koi.feature.player.cast

import android.view.KeyEvent
import io.github.gladtbam.koi.core.data.KeyBindings
import io.github.gladtbam.koi.core.data.RemoteKeyBindings
import io.github.gladtbam.koi.core.model.RemoteAction
import io.github.gladtbam.koi.core.model.SeekSeconds
import io.github.gladtbam.koi.feature.player.KeyInput
import io.github.gladtbam.koi.feature.player.KeyPressTracker
import io.github.gladtbam.koi.feature.player.PlayerOverlays
import io.github.gladtbam.koi.feature.player.RemoteKeys
import io.github.gladtbam.koi.feature.player.Scrubber
import io.github.gladtbam.koi.feature.player.SidePanel
import io.github.gladtbam.koi.feature.player.TrackCycling

/** 按键直接换了字幕或音轨。[serial] 每次都不同，连按时提示重新计时。 */
internal sealed interface CastKeyFeedback {
    val serial: Int

    data class Subtitle(val index: Int?, override val serial: Int) : CastKeyFeedback

    data class Audio(val index: Int, override val serial: Int) : CastKeyFeedback
}

/**
 * 投屏播放页上遥控器按键做什么，规则和普通播放页（PlayerKeys）一样，也用设置里的遥控器按键 [bindings]：
 * 控制栏、面板打开时方向键和确认键用来移动焦点，其他键照样执行。投屏没有的功能（换集、章节、画质等）对应的键不处理。
 */
internal class CastKeys(
    private val state: () -> CastUiState,
    private val bindings: () -> KeyBindings,
    private val seekSeconds: () -> SeekSeconds,
    private val durationMillis: () -> Long,
    private val actions: CastActions,
    private val overlays: PlayerOverlays,
    private val scrubber: Scrubber,
    private val onExit: () -> Unit,
    private val onFeedback: (CastKeyFeedback) -> Unit,
) {
    private val tracker = KeyPressTracker()
    private var feedbackSerial = 0

    /** 执行了长按，松开之前都不再处理。 */
    private var swallowed: Int? = null

    /** 按键先到这里，返回 true 表示处理了，不再往下传。 */
    fun onPreviewKey(key: KeyInput): Boolean = when {
        swallowed == key.keyCode && (!key.down || key.repeatCount > 0) -> {
            if (!key.down) swallowed = null
            true
        }
        // 焦点在控制栏、面板里时 Compose 会先拿走返回键，见 PlayerKeys.onPreviewKey
        key.keyCode == KeyEvent.KEYCODE_BACK -> {
            if (!key.down && !key.canceled) onBack()
            true
        }
        else -> state().error == null && onBoundKey(key)
    }

    /** 控制栏、面板里都没人要的方向键和确认键：画面上没有东西时按绑定执行。 */
    fun onKey(key: KeyInput): Boolean {
        val keyCode = RemoteKeyBindings.canonical(key.keyCode)
        if (!RemoteKeyBindings.isNavigation(keyCode)) return false
        if (!key.down && tracker.isPending(keyCode)) return dispatch(keyCode, key)
        if (overlays.takesFocus || state().error != null) return false
        return dispatch(keyCode, key)
    }

    /** 返回：从最上面的开始一层层收起，都收起了再按两次退出。 */
    fun onBack() = when {
        state().error != null -> onExit()
        overlays.panel != null -> overlays.panel = null
        scrubber.target != null -> scrubber.cancel()
        overlays.controls -> overlays.controls = false
        overlays.exitArmed -> onExit()
        else -> overlays.exitArmed = true
    }

    /** 快进或快退一步，打开控制栏看得到到了哪里。 */
    fun scrub(forward: Boolean, repeatCount: Int) {
        if (scrubber.step(forward, repeatCount, seekSeconds().stepMillis)) overlays.controls = true
    }

    private fun onBoundKey(key: KeyInput): Boolean {
        val keyCode = RemoteKeyBindings.canonical(key.keyCode)
        if (RemoteKeyBindings.isNavigation(keyCode)) return false
        // 没用上的媒体键不交给系统：系统会转给正在播放的 Koi
        return dispatch(keyCode, key) || RemoteKeyBindings.isMediaKey(keyCode)
    }

    /** 返回 false 表示这个键没有对应或者现在做不了，交给系统。 */
    private fun dispatch(keyCode: Int, key: KeyInput): Boolean {
        val press = bindings().press[keyCode]
        val longPress = bindings().longPress[keyCode]
        if (press == null && longPress == null) return false
        if (!key.down) {
            return when (tracker.onUp(keyCode)) {
                KeyPressTracker.Outcome.PRESS -> {
                    press?.let { perform(it, keyCode, repeatCount = 0) }
                    true
                }
                KeyPressTracker.Outcome.IGNORE -> press != null && canPerform(press)
                else -> true
            }
        }
        return when (tracker.onDown(keyCode, key.repeatCount, hasLongPress = longPress != null)) {
            KeyPressTracker.Outcome.PRESS_NOW -> press != null && perform(press, keyCode, key.repeatCount)
            KeyPressTracker.Outcome.LONG_PRESS -> {
                // 打开了面板时，松开的那一下不能算按了面板里的选项
                swallowed = key.keyCode
                tracker.cancel()
                longPress?.let { perform(it, keyCode, repeatCount = 0) }
                true
            }
            else -> true
        }
    }

    private fun canPerform(action: RemoteAction): Boolean = when (action) {
        RemoteAction.PLAY_PAUSE, RemoteAction.PLAY, RemoteAction.PAUSE,
        RemoteAction.SCRUB_BACK, RemoteAction.SCRUB_FORWARD, RemoteAction.SEEK_BACK, RemoteAction.SEEK_FORWARD,
        RemoteAction.CHAPTER_OR_BIG_STEP_BACK, RemoteAction.CHAPTER_OR_BIG_STEP_FORWARD,
        RemoteAction.JUMP_BY_DIGIT, RemoteAction.SHOW_CONTROLS, RemoteAction.EXIT,
        -> true
        RemoteAction.SUBTITLE_PANEL -> state().subtitleOptions.isNotEmpty()
        RemoteAction.AUDIO_PANEL -> state().audioOptions.isNotEmpty()
        RemoteAction.NEXT_SUBTITLE -> state().subtitleOptions.any { it.available }
        RemoteAction.NEXT_AUDIO -> TrackCycling.nextAudio(state().audioOptions, state().selectedAudio) != null
        else -> false
    }

    /** 快退快进按住会连续执行，其他的按住只算一次。 */
    private fun perform(action: RemoteAction, keyCode: Int, repeatCount: Int): Boolean {
        if (!canPerform(action)) return false
        when (action) {
            RemoteAction.SCRUB_BACK -> scrub(forward = false, repeatCount)
            RemoteAction.SCRUB_FORWARD -> scrub(forward = true, repeatCount)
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
            RemoteAction.CHAPTER_OR_BIG_STEP_BACK -> showingControls { scrubber.bigStep(forward = false) }
            RemoteAction.CHAPTER_OR_BIG_STEP_FORWARD -> showingControls { scrubber.bigStep(forward = true) }
            RemoteAction.JUMP_BY_DIGIT ->
                RemoteKeyBindings.digit(keyCode)?.let { RemoteKeys.seekTarget(durationMillis(), it) }
                    ?.let { showingControls { scrubber.seekTo(it) } }
            RemoteAction.SHOW_CONTROLS -> overlays.openControls()
            RemoteAction.SUBTITLE_PANEL -> overlays.openPanel(SidePanel.Subtitles)
            RemoteAction.AUDIO_PANEL -> overlays.openPanel(SidePanel.Audio)
            RemoteAction.NEXT_SUBTITLE -> {
                val next = TrackCycling.nextSubtitle(state.subtitleOptions, state.selectedSubtitle)
                actions.selectSubtitle(next)
                onFeedback(CastKeyFeedback.Subtitle(next, ++feedbackSerial))
            }
            RemoteAction.NEXT_AUDIO -> TrackCycling.nextAudio(state.audioOptions, state.selectedAudio)?.let { next ->
                actions.selectAudio(next)
                onFeedback(CastKeyFeedback.Audio(next, ++feedbackSerial))
            }
            RemoteAction.EXIT -> onExit()
            else -> Unit
        }
    }

    private inline fun showingControls(action: () -> Unit) {
        action()
        overlays.controls = true
    }
}
