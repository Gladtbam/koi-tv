package io.github.gladtbam.koi.feature.player

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.media3.common.Player
import io.github.gladtbam.koi.core.designsystem.pointerTap
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.model.SkipMode
import io.github.gladtbam.koi.core.ui.positionText
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.delay

/** 多久看一次播到了哪个可跳过的片段。 */
private const val SEGMENT_POLL_MS = 250L

/** 进入片段后跳过提示显示多久。 */
private const val SKIP_PROMPT_MS = 8_000L

/** 对齐字幕的提示显示多久。 */
private const val SUBTITLE_OFFER_MS = 10_000L

/** 回到跳转前位置的提示显示多久。 */
private const val JUMP_BACK_MS = 6_000L

/** 右下角的几种提示，同时只显示一种，排在前面的先显示。 */
internal enum class CornerPrompt {
    /** 自动跳过了片段，按返回键撤销。 */
    AUTO_SKIPPED,

    /** 播到了能跳过的片段，按确认键跳过。 */
    SKIP,

    /** 刚跳得很远，按返回键回去。 */
    JUMP_BACK,

    /** 外挂字幕对不上，按确认键对齐。 */
    ALIGN_SUBTITLES,
}

/** 右下角现在显示哪一种提示；没有或者被盖住时为 null。 */
internal fun cornerPrompt(state: PlayerUiState.Ready, overlays: PlayerOverlays): CornerPrompt? = when {
    overlays.covered || state.error != null -> null
    state.autoSkipped != null -> CornerPrompt.AUTO_SKIPPED
    overlays.skipPrompt != null -> CornerPrompt.SKIP
    state.jumpedFrom?.offered == true -> CornerPrompt.JUMP_BACK
    state.subtitleOffer != null -> CornerPrompt.ALIGN_SUBTITLES
    else -> null
}

/** 播到可以跳过的片段时在右下角提示，设置成自动跳过的直接跳。 */
@Composable
internal fun TrackSkipSegments(
    state: PlayerUiState.Ready,
    player: Player,
    actions: PlayerActions,
    overlays: PlayerOverlays,
    scrubber: Scrubber,
) {
    // 片段不多，每隔一会儿看看播到了哪个片段就够了，不用跟着每一帧
    val skipSegments = state.skipSegments
    val skipPreferences = state.skipPreferences
    LaunchedEffect(player, skipSegments, skipPreferences) {
        overlays.segment = null
        val segments = skipSegments.filter { skipPreferences.modeOf(it.type) != SkipMode.NEVER }
        if (segments.isEmpty()) return@LaunchedEffect
        var previous: Long? = null
        while (true) {
            val position = player.currentPosition
            val segment = SkipSegments.active(segments, position)
            // 还在加载、在换显示模式时不跳，等真的播起来
            val playing = player.isPlaying
            val skipped =
                playing && segment != null && scrubber.target == null &&
                    skipPreferences.modeOf(segment.type) == SkipMode.AUTO &&
                    SkipSegments.reachedByPlaying(segment, previous, position) && actions.skipping.autoSkip(segment)
            overlays.segment = segment.takeUnless { skipped }
            if (playing) previous = position
            delay(SEGMENT_POLL_MS)
        }
    }
    // 认出片头就自动跳过时可能正按着左右键：不然跳过以后又会跳回去
    LaunchedEffect(state.autoSkipped) { if (state.autoSkipped != null) scrubber.cancel() }
    // 每进入一个片段提示一次，过一会儿自己收起；退回去再进来会再提示。控制栏或面板打开时收起，
    // 关上时还在片段里就再提示一次：跳过只能在提示显示时按确认键
    LaunchedEffect(overlays.segment, overlays.covered) {
        overlays.skipPrompt = overlays.segment.takeIf { !overlays.covered }
        if (overlays.skipPrompt != null) {
            delay(SKIP_PROMPT_MS)
            overlays.skipPrompt = null
        }
    }
    // 后面这两种看得见时才算时间：对齐字幕的提示一共只有几次，跳转后控制栏还会盖着一会儿
    val prompt = cornerPrompt(state, overlays)
    LaunchedEffect(prompt, state.subtitleOffer, state.jumpedFrom) {
        when (prompt) {
            CornerPrompt.JUMP_BACK -> {
                delay(JUMP_BACK_MS)
                actions.jumps.expire()
            }
            CornerPrompt.ALIGN_SUBTITLES -> {
                delay(SUBTITLE_OFFER_MS)
                actions.subtitleOffers.expire()
            }
            CornerPrompt.AUTO_SKIPPED, CornerPrompt.SKIP, null -> Unit
        }
    }
}

/** 右下角的提示，见 [CornerPrompt]。[onTap] 是用鼠标或手指点了它：和按提示里写的那个键一样。 */
@Composable
internal fun BoxScope.SkipPrompts(state: PlayerUiState.Ready, overlays: PlayerOverlays, onTap: () -> Unit) {
    val (text, hint) = when (cornerPrompt(state, overlays)) {
        CornerPrompt.AUTO_SKIPPED -> state.autoSkipped?.let {
            stringResource(it.type.skippedLabelRes()) to stringResource(R.string.player_skipped_hint)
        }
        CornerPrompt.SKIP -> overlays.skipPrompt?.let {
            stringResource(it.type.skipLabelRes()) to stringResource(R.string.player_skip_hint)
        }
        CornerPrompt.JUMP_BACK -> state.jumpedFrom?.let {
            stringResource(R.string.player_jump_back, positionText(it.positionMillis)) to
                stringResource(R.string.player_jump_back_hint)
        }
        CornerPrompt.ALIGN_SUBTITLES -> state.subtitleOffer?.let {
            val text = if (it.laterMillis > 0) R.string.player_subtitles_early else R.string.player_subtitles_late
            stringResource(text, tenths(it.laterMillis)) to stringResource(R.string.player_subtitles_align_hint)
        }
        null -> null
    } ?: return
    SkipPrompt(
        text = text,
        hint = hint,
        modifier = Modifier
            .align(Alignment.BottomEnd)
            .padding(horizontal = KoiDimens.SafeAreaHorizontal, vertical = KoiDimens.SafeAreaVertical)
            .pointerTap(onTap),
    )
}

/** 差多少秒，写到一位小数，不带正负号。 */
private fun tenths(millis: Long): String = "%.1f".format(Locale.getDefault(), abs(millis) / 1_000f)
