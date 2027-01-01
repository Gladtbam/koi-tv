package io.github.gladtbam.koi.feature.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import io.github.gladtbam.koi.core.data.PlaybackSettings
import io.github.gladtbam.koi.core.ui.isScreenReaderOn
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

// 画面上盖着的内容什么时候自己出现和收起，只有普通播放页有；和投屏一样的在 PlaybackHints

/** 逐帧看时缓冲超过这么久才转圈。 */
private const val FRAME_STEP_SPINNER_DELAY_MS = 1_000L

/**
 * 过 [controlBarSeconds] 秒没按键就收起控制栏；拖动停下来后跳过去；暂停久了显示片名和简介。
 */
@Composable
internal fun HideOverlays(
    state: PlayerUiState.Ready,
    overlays: PlayerOverlays,
    scrubber: Scrubber,
    controlBarSeconds: Int,
    groupWaiting: Boolean,
) {
    // 服务器说这个账号不能转码时没有画质可选了，开着的画质面板也收起
    LaunchedEffect(state.canPickQuality) {
        if (!state.canPickQuality && overlays.panel == SidePanel.Quality) overlays.panel = null
    }
    HideControls(state, overlays, scrubber, controlBarSeconds)
    val stays = controlBarSeconds == 0
    if (stays) MakeRoomForPrompts(state, overlays)
    val screenReaderOn = isScreenReaderOn()
    // 开着面板、在选章节或剧集、在拖动进度时不打扰；读屏开着时也不收起控制栏，念到一半焦点会被拿走
    val idlePaused = state.pauseInfo && !screenReaderOn && state.isPaused && !groupWaiting && overlays.panel == null &&
        !overlays.info && !overlays.keyHelp && !overlays.frameStep && !overlays.locked && overlays.row == null &&
        scrubber.target == null && !(stays && overlays.controls)
    LaunchedEffect(idlePaused, overlays.interactions) {
        overlays.pauseInfo = false
        if (idlePaused) {
            delay(PAUSE_INFO_DELAY_MS)
            overlays.controls = false
            overlays.pauseInfo = true
        }
    }
    LaunchedEffect(overlays.controls) {
        if (!overlays.controls) overlays.row = null
    }
}

/**
 * 控制栏设成一直显示、正开着时，右下角的提示（跳过片头、已经跳过了、对齐字幕）显示不出来：等没在按键了就收起来让它显示。
 * 每个提示只收起一次，用户再打开就不动了。
 */
@Composable
private fun MakeRoomForPrompts(state: PlayerUiState.Ready, overlays: PlayerOverlays) {
    val prompt: Any? = state.autoSkipped ?: overlays.segment ?: state.subtitleOffer
    val spoken = isScreenReaderOn()
    var idle by remember { mutableStateOf(false) }
    LaunchedEffect(overlays.interactions, spoken) {
        idle = false
        val timeout = controlsTimeoutMillis(PlaybackSettings().controlBarSeconds, spoken) ?: return@LaunchedEffect
        // 上一集就开着、早就没在按键了的不用再等：自动跳过片尾后的提示只显示几秒
        delay(overlays.idleIn(timeout))
        idle = true
    }
    var seen by remember(prompt) { mutableStateOf(prompt == null || !overlays.controls) }
    LaunchedEffect(prompt, idle, state.isPlaying, overlays.row) {
        if (seen || !idle || !state.isPlaying || overlays.row != null) return@LaunchedEffect
        seen = true
        overlays.controls = false
    }
}

/** 第一次播放时，画面出来后先停下来显示按键说明；没按键、从手机或耳机接着播放时也收起。 */
@Composable
internal fun ShowKeyHelp(
    state: PlayerUiState.Ready,
    actions: PlayerActions,
    overlays: PlayerOverlays,
    keys: PlayerKeys,
) {
    val currentState by rememberUpdatedState(state)
    LaunchedEffect(Unit) {
        snapshotFlow { currentState.isPlaying && !currentState.isBuffering }.first { it }
        if (!actions.keyHelp.open()) return@LaunchedEffect
        overlays.keyHelp = true
        overlays.controls = false
        snapshotFlow { currentState.isPlaying }.first { !it }
        snapshotFlow { currentState.isPlaying }.first { it }
        keys.closeKeyHelp()
    }
}

/** 接着播放了（手机、耳机上也能按）、打开了控制栏或者出错时，不再逐帧看；不逐帧看了就让播放器跟到画面上这一帧。 */
@Composable
internal fun CloseFrameStep(state: PlayerUiState.Ready, actions: PlayerActions, overlays: PlayerOverlays) {
    val currentState by rememberUpdatedState(state)
    LaunchedEffect(overlays.frameStep) {
        if (!overlays.frameStep) {
            actions.frames.close()
            return@LaunchedEffect
        }
        // 刚开始时，暂停还没反映到界面状态上
        snapshotFlow { currentState.wantsToPlay }.first { !it }
        snapshotFlow { currentState.wantsToPlay || currentState.error != null || overlays.takesFocus }.first { it }
        overlays.frameStep = false
    }
}

/** 要不要显示缓冲的转圈。逐帧后退要跳转，每一步都会缓冲一小会儿，等久了才显示。 */
@Composable
internal fun showsBuffering(isBuffering: Boolean, frameStep: Boolean): Boolean {
    if (!frameStep) return isBuffering
    val waitedLong by produceState(false, isBuffering) {
        value = false
        if (isBuffering) {
            delay(FRAME_STEP_SPINNER_DELAY_MS)
            value = true
        }
    }
    return waitedLong
}
