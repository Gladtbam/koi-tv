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
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.delay

/** 多久看一次播到了哪个可跳过的片段。 */
private const val SEGMENT_POLL_MS = 250L

/** 进入片段后跳过提示显示多久。 */
private const val SKIP_PROMPT_MS = 8_000L

/** 对齐字幕的提示显示多久。 */
private const val SUBTITLE_OFFER_MS = 10_000L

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
    // 对齐字幕的提示一共只有几次：面板盖着、在提示跳过片头时看不到它，不算时间
    val offer = state.subtitleOffer
    val visible = !overlays.covered && overlays.skipPrompt == null && state.autoSkipped == null && state.error == null
    LaunchedEffect(offer, visible) {
        if (offer == null || !visible) return@LaunchedEffect
        delay(SUBTITLE_OFFER_MS)
        actions.subtitleOffers.expire()
    }
}

/** 右下角的提示：跳过片段，或者对齐外挂字幕。[onTap] 是用鼠标或手指点了它：和按提示里写的那个键一样。 */
@Composable
internal fun BoxScope.SkipPrompts(state: PlayerUiState.Ready, overlays: PlayerOverlays, onTap: () -> Unit) {
    if (!overlays.covered && state.error == null) {
        val corner = Modifier
            .align(Alignment.BottomEnd)
            .padding(horizontal = KoiDimens.SafeAreaHorizontal, vertical = KoiDimens.SafeAreaVertical)
            .pointerTap(onTap)
        val prompt = overlays.skipPrompt
        val autoSkipped = state.autoSkipped
        val offer = state.subtitleOffer
        if (autoSkipped != null) {
            SkipPrompt(
                stringResource(autoSkipped.type.skippedLabelRes()),
                stringResource(R.string.player_skipped_hint),
                corner,
            )
        } else if (prompt != null) {
            SkipPrompt(stringResource(prompt.type.skipLabelRes()), stringResource(R.string.player_skip_hint), corner)
        } else if (offer != null) {
            val text = if (offer.laterMillis > 0) R.string.player_subtitles_early else R.string.player_subtitles_late
            SkipPrompt(
                text = stringResource(text, tenths(offer.laterMillis)),
                hint = stringResource(R.string.player_subtitles_align_hint),
                modifier = corner,
            )
        }
    }
}

/** 差多少秒，写到一位小数，不带正负号。 */
private fun tenths(millis: Long): String = "%.1f".format(Locale.getDefault(), abs(millis) / 1_000f)
