package io.github.gladtbam.koi.feature.player

import androidx.annotation.StringRes
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.model.ServerDown
import io.github.gladtbam.koi.core.model.WifiAdvice
import io.github.gladtbam.koi.core.ui.LocalServerDown
import io.github.gladtbam.koi.core.ui.MediaNumbers
import io.github.gladtbam.koi.core.ui.SidePanelWidth
import io.github.gladtbam.koi.core.ui.isScreenReaderOn
import io.github.gladtbam.koi.core.ui.spokenNow
import io.github.gladtbam.koi.core.ui.wifiAdviceText
import io.github.gladtbam.koi.core.ui.wifiLink
import io.github.gladtbam.koi.player.engine.BufferingState
import io.github.gladtbam.koi.player.engine.KoiPlayback
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

// 普通播放页（PlayerScreen）和投屏（CastPlayerScreen）一样的提示和计时

/** 读屏开着时的，等它念完。 */
private const val SPOKEN_CONTROLS_TIMEOUT_MS = 20_000L

/** 快进快退停下来这么久之后才真正跳转，连按几下只跳一次。 */
private const val SCRUB_COMMIT_DELAY_MS = 700L

/** 第一次按返回键后，这段时间内再按一次才退出。 */
private const val EXIT_CONFIRM_WINDOW_MS = 2_500L

/** 缓冲超过这么久才写出进度和网速，跳转后的一小会儿不写；之后每隔 [BUFFERING_DETAIL_INTERVAL_MS] 更新。 */
private const val BUFFERING_DETAIL_DELAY_MS = 1_000L
private const val BUFFERING_DETAIL_INTERVAL_MS = 500L

/** 缓冲的说明离画面中心多远，在转圈下面。 */
private val SPINNER_CLEARANCE = 40.dp

/** 没有能播放的音轨时，开始播放后提示这么久。 */
private const val NO_AUDIO_NOTICE_MS = 8_000L

/**
 * 过 [seconds] 秒没按键就收起控制栏，0 是不收起；拖动停下来后跳过去；按过一次返回键后过一会儿不算了。
 */
@Composable
internal fun HideControls(status: PlaybackStatus, overlays: PlayerOverlays, scrubber: Scrubber, seconds: Int) {
    LaunchedEffect(scrubber.settling) {
        if (scrubber.settling != null) {
            delay(SCRUB_COMMIT_DELAY_MS)
            scrubber.commit()
        }
    }
    val screenReaderOn = isScreenReaderOn()
    // 焦点在下方的章节、剧集里时不自动收起，等选好或者按返回键
    LaunchedEffect(overlays.controls, status.isPlaying, scrubber.target, overlays.interactions, overlays.row) {
        val timeout = controlsTimeoutMillis(seconds, screenReaderOn) ?: return@LaunchedEffect
        if (overlays.controls && status.isPlaying && scrubber.target == null && overlays.row == null) {
            delay(timeout)
            overlays.controls = false
        }
    }
    LaunchedEffect(overlays.exitArmed) {
        if (overlays.exitArmed) {
            delay(EXIT_CONFIRM_WINDOW_MS)
            overlays.exitArmed = false
        }
    }
}

/** 没按键多久以后收起控制栏，设置的是 [seconds] 秒；null 是一直不收起。读屏开着时（[spoken]）要来得及念完。 */
internal fun controlsTimeoutMillis(seconds: Int, spoken: Boolean): Long? =
    if (seconds <= 0) null else maxOf(seconds * 1000L, if (spoken) SPOKEN_CONTROLS_TIMEOUT_MS else 0)

/**
 * 音轨都解不了码时播放器照样播放画面，只是没有声音，要告诉用户：该提示时返回 true。
 * 轨道信息在加载时就有了，等画面真正动起来再开始计时，免得提示在加载画面上就过去了。
 */
@Composable
internal fun showsNoAudioNotice(status: PlaybackStatus): Boolean {
    val currentStatus by rememberUpdatedState(status)
    val shown by produceState(false) {
        snapshotFlow {
            currentStatus.isPlaying && !currentStatus.isBuffering && hasNoPlayableAudio(currentStatus.audioOptions)
        }.first { it }
        value = true
        delay(NO_AUDIO_NOTICE_MS)
        value = false
    }
    return shown
}

/**
 * 缓冲的转圈。等了一会儿还没好时下面写上缓冲到多少、下载多快；断网了写正在重新连接。
 * 找到了卡住的原因 [stall] 时写在最下面，[canLowerQuality] 时说明可以换低画质。
 */
@Composable
internal fun BufferingHint(
    playback: KoiPlayback,
    reconnecting: Boolean,
    modifier: Modifier = Modifier,
    stall: Stall? = null,
    canLowerQuality: Boolean = false,
) {
    val progress by produceState<BufferingState?>(null, playback) {
        delay(BUFFERING_DETAIL_DELAY_MS)
        while (true) {
            value = playback.buffering()
            delay(BUFFERING_DETAIL_INTERVAL_MS)
        }
    }
    // 文字出来时转圈不跟着挪位置
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Spinner()
        val below = Modifier.belowCenter(SPINNER_CLEARANCE)
        val shown = progress
        if (reconnecting) {
            PlayerHint(stringResource(LocalServerDown.current.reconnectingText()), below)
        } else if (shown != null) {
            BufferingDetail(shown, stall, canLowerQuality, below)
        }
    }
}

@StringRes
private fun ServerDown?.reconnectingText() = when (this) {
    null -> R.string.player_reconnecting
    ServerDown.RESTARTING -> R.string.player_reconnecting_restarting
    ServerDown.STOPPED -> R.string.player_reconnecting_stopped
}

/** 上边在中心往下 [distance] 的地方：几行字也不会盖住中间的转圈。 */
private fun Modifier.belowCenter(distance: Dp) = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    layout(placeable.width, 0) { placeable.place(0, distance.roundToPx()) }
}

@Composable
private fun BufferingDetail(progress: BufferingState, stall: Stall?, canLowerQuality: Boolean, modifier: Modifier) {
    val context = LocalContext.current
    val wifi = remember(stall) { if (stall?.maybeNetwork == true) wifiLink(context) else null }
    val reason = stall?.let { stallText(it, canLowerQuality, wifi?.advice(it.network ?: it.actual)) }
    // 速度每半秒变一次，不让读屏软件一直念；原因念一次
    HintCard(if (reason == null) modifier else modifier.widthIn(max = 640.dp).spokenNow(reason)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            // 原因里的几个数都是 Mbps，速度也换成一样的好比较
            val speed = if (reason == null) {
                MediaNumbers.speed(progress.bytesPerSecond)
            } else {
                MediaNumbers.bitrate(progress.bytesPerSecond * Byte.SIZE_BITS)
            }
            Text(
                stringResource(R.string.player_buffering, progress.percent, speed),
                style = MaterialTheme.typography.bodyLarge,
            )
            if (reason != null) Text(reason, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
            if (progress.isLonger) {
                Text(
                    stringResource(R.string.player_buffering_longer),
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun stallText(stall: Stall, canLowerQuality: Boolean, wifi: WifiAdvice?): String {
    val network = stall.network?.let(MediaNumbers::bitrate).orEmpty()
    val reason = when (stall.cause) {
        StallCause.SERVER -> stringResource(R.string.player_stall_server, network)
        StallCause.TRANSCODER -> stringResource(R.string.player_stall_transcoder, network)
        StallCause.NETWORK -> stringResource(R.string.player_stall_network)
        StallCause.UNKNOWN -> null
    }
    val numbers = stall.needed?.let {
        stringResource(R.string.player_stall_numbers, MediaNumbers.bitrate(it), MediaNumbers.bitrate(stall.actual))
    }
    // 服务器读文件慢时，转码也要先读原文件，换低画质没有用
    val advice = stringResource(R.string.player_stall_lower_quality)
        .takeIf { canLowerQuality && (stall.cause == StallCause.NETWORK || stall.cause == StallCause.TRANSCODER) }
    return listOfNotNull(reason, numbers, wifi?.let { wifiAdviceText(it) }, advice).joinToString("\n")
}

/**
 * 几句提示排在一起。平时放在顶部，免得挡住底部的字幕；控制栏打开时顶部是标题，提示放到画面中间
 * （控制栏上的上一集、下一集按钮也会出提示，比如“已经是第一集了”）。[belowTitle]：左上角写着刚换到的是哪一集，提示放到它下面。
 */
@Composable
internal fun BoxScope.Hints(
    overlays: PlayerOverlays,
    belowTitle: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = when {
            // 面板占着右边，提示放在左边剩下的地方
            overlays.panel != null ->
                Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(
                    start = KoiDimens.SafeAreaHorizontal,
                    top = KoiDimens.SafeAreaVertical,
                    end = SidePanelWidth + KoiDimens.PanelInset,
                )
            overlays.controls -> Modifier.align(Alignment.Center)
            else ->
                Modifier.align(Alignment.TopCenter)
                    .padding(top = KoiDimens.SafeAreaVertical + if (belowTitle) NewItemTitleRoom else 0.dp)
        },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

/** 播放时不让电视进入屏保或息屏；暂停后恢复系统设置。 */
@Composable
internal fun KeepScreenOn(enabled: Boolean) {
    val view = LocalView.current
    DisposableEffect(view, enabled) {
        view.keepScreenOn = enabled
        onDispose { view.keepScreenOn = false }
    }
}

/** 加载和缓冲时的转圈。角度只在绘制时读取，转动时不会触发重组。 */
@Composable
internal fun Spinner(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "spinner")
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(durationMillis = 1_000, easing = LinearEasing)),
        label = "angle",
    )
    val color = MaterialTheme.colorScheme.onSurface
    Canvas(modifier = modifier.size(48.dp)) {
        drawArc(
            color = color,
            startAngle = angle,
            sweepAngle = 270f,
            useCenter = false,
            style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round),
        )
    }
}
