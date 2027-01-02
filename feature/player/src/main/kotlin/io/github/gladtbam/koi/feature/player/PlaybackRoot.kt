package io.github.gladtbam.koi.feature.player

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import io.github.gladtbam.koi.core.designsystem.onPointerActivity
import io.github.gladtbam.koi.core.designsystem.pointerTap
import io.github.gladtbam.koi.core.ui.spokenAs
import io.github.gladtbam.koi.core.ui.tryRequestFocus

/** 整个画面：控制栏收起时焦点在它上面，按键、鼠标和触摸都先到这里。[title] 是读屏停在画面上时念的。 */
internal fun Modifier.playbackRoot(
    focus: FocusRequester,
    title: String,
    keys: PlaybackKeys,
    overlays: PlayerOverlays,
    hasError: Boolean,
    /** 按住加速时不停地收到重复，不算在操作，控制栏照常收起。 */
    ignoresKeys: () -> Boolean = { false },
): Modifier = fillMaxSize()
    .focusRequester(focus)
    // 上面有别的内容时不能有文字，不然读屏会把焦点从面板拉回画面
    .then(if (overlays.takesFocus || hasError) Modifier else Modifier.spokenAs(title))
    .onPreviewKeyEvent { event ->
        if (!ignoresKeys()) overlays.touch()
        event.toInput()?.let(keys::onPreviewKey) == true
    }
    .onKeyEvent { event -> event.toInput()?.let(keys::onKey) == true }
    .focusable()
    .onPointerActivity { overlays.touch() }
    .pointerTap(keys::onTap)

/** 控制栏打开时焦点在进度条上，什么都没打开时在整个画面上；面板、出错时各自放焦点。 */
@Composable
internal fun PlaybackFocusEffect(
    overlays: PlayerOverlays,
    hasError: Boolean,
    rootFocus: FocusRequester,
    seekBarFocus: FocusRequester,
) {
    LaunchedEffect(overlays.controls, overlays.panel != null, overlays.info, hasError) {
        // 等一帧，让控件先挂上焦点请求器
        withFrameNanos { }
        when {
            hasError -> Unit
            // 直接打开到章节那一排时，焦点由控制栏给到当前章节
            overlays.controls -> if (overlays.row == null) seekBarFocus.tryRequestFocus()
            overlays.panel == null && !overlays.info -> rootFocus.tryRequestFocus()
        }
    }
}
