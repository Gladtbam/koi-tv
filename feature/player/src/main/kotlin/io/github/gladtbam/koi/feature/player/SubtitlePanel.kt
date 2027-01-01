package io.github.gladtbam.koi.feature.player

import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.key
import androidx.compose.ui.res.stringResource
import io.github.gladtbam.koi.core.model.SubtitleLook
import io.github.gladtbam.koi.core.model.SubtitleTiming
import io.github.gladtbam.koi.core.ui.R as UiR
import io.github.gladtbam.koi.core.ui.TrackListItem
import io.github.gladtbam.koi.core.ui.isBitmapSubtitle
import io.github.gladtbam.koi.core.ui.isStyledSubtitle
import io.github.gladtbam.koi.core.ui.positionText
import io.github.gladtbam.koi.core.ui.subtitleTrackText
import io.github.gladtbam.koi.core.ui.tryRequestFocus

/**
 * 右侧的字幕面板。选了马上生效，面板不收起，返回键收起。
 * 显示字幕时最上面一行调字幕延迟：左键提前，右键延后，确认键恢复；下一行校正越播越偏的字幕。下面可以再选第二条字幕。
 */
@Composable
internal fun SubtitlePanel(
    state: PlayerUiState.Ready,
    /** 画面正按 HDR 显示：亮度调的是 HDR 的那一份。 */
    showsHdr: Boolean,
    onSelectSubtitle: (Int?) -> Unit,
    onSelectSecondarySubtitle: (Int?) -> Unit,
    onSubtitleDelayChange: ((Long) -> Long) -> Unit,
    onAlignSubtitles: () -> Unit,
    onSubtitleLookChange: ((SubtitleLook) -> SubtitleLook) -> Unit,
    onAddFromPhone: () -> Unit,
    onSearchOnline: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // 打开时焦点放在当前字幕上
    val selectedFocus = remember { FocusRequester() }
    val firstFocus = remember { FocusRequester() }
    FocusOnOpen(selectedFocus, firstFocus)
    val unavailable = stringResource(R.string.player_track_unavailable)
    // 大小只对 libass 画的 ASS 和图形字幕起作用，各调各的；第二条是时也算
    val shownCodecs = state.subtitleOptions
        .filter { it.track.index == state.selectedSubtitle || it.track.index == state.selectedSecondarySubtitle }
        .map { it.track.codec }
    val styled = shownCodecs.any(::isStyledSubtitle)
    val bitmap = shownCodecs.any(::isBitmapSubtitle)
    // 当前字幕前面有标题、字幕时间、越播越偏、大小（ASS 和图形字幕才有）、亮度、关闭字幕几行
    val listState =
        rememberPanelListState(
            5 + listOf(styled, bitmap).count { it } +
                state.subtitleOptions.indexOfFirst { it.track.index == state.selectedSubtitle },
        )

    PanelColumn(
        stringResource(UiR.string.ui_control_subtitles),
        modifier,
        listState,
        onFocusedRowGone = { if (!selectedFocus.tryRequestFocus()) firstFocus.tryRequestFocus() },
    ) {
        item(key = "subtitles-title") { SectionTitle(stringResource(UiR.string.ui_control_subtitles)) }
        if (state.selectedSubtitle != null) {
            item(key = "subtitle-delay") { SubtitleDelayItem(state.subtitleTiming, onSubtitleDelayChange) }
            item(key = "subtitle-drift") {
                SubtitleDriftItem(state.subtitleTiming, state.subtitleAlignment, onAlignSubtitles)
            }
            if (styled) {
                item(key = "subtitle-size") { SubtitleSizeItem(state.subtitleLook, onSubtitleLookChange) }
            }
            if (bitmap) {
                item(key = "bitmap-size") { BitmapSizeItem(state.subtitleLook, onSubtitleLookChange) }
            }
            item(key = "subtitle-brightness") {
                SubtitleBrightnessItem(state.subtitleLook, showsHdr, onSubtitleLookChange)
            }
        }
        item(key = "subtitle-off") {
            val selected = state.selectedSubtitle == null
            TrackListItem(
                headline = stringResource(
                    // 一条字幕都没有时没有什么可关的
                    if (state.subtitleOptions.isEmpty()) UiR.string.ui_no_subtitles else R.string.player_subtitles_off,
                ),
                supporting = null,
                selected = selected,
                onClick = { onSelectSubtitle(null) },
                modifier = Modifier
                    .focusRequester(firstFocus)
                    .then(if (selected) Modifier.focusRequester(selectedFocus) else Modifier),
            )
        }
        items(state.subtitleOptions, key = { "subtitle/${it.track.index}" }) { option ->
            val selected = state.selectedSubtitle == option.track.index
            OptionItem(
                text = subtitleTrackText(option.track),
                available = option.available,
                unavailableLabel = unavailable,
                selected = selected,
                onClick = { onSelectSubtitle(option.track.index) },
                modifier = if (selected) Modifier.focusRequester(selectedFocus) else Modifier,
            )
        }
        // 第二条字幕：显示着字幕、还有别的字幕可选时才有
        val secondaryOptions = state.subtitleOptions.filter { it.track.index != state.selectedSubtitle }
        if (state.selectedSubtitle != null && secondaryOptions.isNotEmpty()) {
            item(key = "secondary-title") { SectionTitle(stringResource(R.string.player_secondary_subtitles)) }
            item(key = "secondary-off") {
                TrackListItem(
                    headline = stringResource(R.string.player_secondary_subtitles_off),
                    supporting = null,
                    selected = state.selectedSecondarySubtitle == null,
                    onClick = { onSelectSecondarySubtitle(null) },
                )
            }
            items(secondaryOptions, key = { "secondary/${it.track.index}" }) { option ->
                OptionItem(
                    text = subtitleTrackText(option.track),
                    available = option.available,
                    unavailableLabel = unavailable,
                    selected = state.selectedSecondarySubtitle == option.track.index,
                    onClick = { onSelectSecondarySubtitle(option.track.index) },
                )
            }
        }
        item(key = "add-from-phone") {
            TrackListItem(
                headline = stringResource(R.string.player_subtitle_add_from_phone),
                supporting = stringResource(R.string.player_subtitle_add_from_phone_detail),
                selected = false,
                onClick = onAddFromPhone,
                showRadio = false,
            )
        }
        // 只有账号确实能让服务器管理字幕时才有，读不到权限时也不显示
        if (state.remoteSubtitlesAllowed) {
            item(key = "search-online") {
                TrackListItem(
                    headline = stringResource(R.string.player_subtitle_search_online),
                    supporting = stringResource(R.string.player_subtitle_search_online_detail),
                    selected = false,
                    onClick = onSearchOnline,
                    showRadio = false,
                )
            }
        }
    }
}

/** 字幕提前或延后，左右键调，按住时步子加大。 */
@Composable
private fun SubtitleDelayItem(timing: SubtitleTiming, onChange: ((Long) -> Long) -> Unit) = AdjustItem(
    title = stringResource(R.string.player_subtitle_delay),
    hint = stringResource(
        when {
            timing.driftPpm != 0 -> R.string.player_subtitle_delay_hint_start
            timing.delayMillis == 0L -> R.string.player_subtitle_delay_hint
            else -> R.string.player_subtitle_delay_hint_reset
        },
    ),
    value = stringResource(R.string.player_delay_value, formatSubtitleDelay(timing.delayMillis)),
    onAdjust = { direction, repeats -> onChange { it + direction * subtitleDelayStep(repeats) } },
    onReset = { onChange { 0 } },
)

@Composable
private fun SubtitleSizeItem(look: SubtitleLook, onChange: ((SubtitleLook) -> SubtitleLook) -> Unit) = AdjustItem(
    title = stringResource(R.string.player_subtitle_size),
    hint = stringResource(
        if (look.assSizePercent == SubtitleLook.DEFAULT_PERCENT) {
            R.string.player_subtitle_size_hint
        } else {
            R.string.player_subtitle_size_hint_reset
        },
    ),
    value = stringResource(R.string.player_percent_value, look.assSizePercent),
    onAdjust = { direction, _ -> onChange { it.resized(direction) } },
    onReset = { onChange { it.copy(assSizePercent = SubtitleLook.DEFAULT_PERCENT) } },
)

@Composable
private fun BitmapSizeItem(look: SubtitleLook, onChange: ((SubtitleLook) -> SubtitleLook) -> Unit) = AdjustItem(
    title = stringResource(R.string.player_bitmap_subtitle_size),
    hint = stringResource(
        if (look.bitmapSizePercent == SubtitleLook.DEFAULT_PERCENT) {
            R.string.player_bitmap_subtitle_size_hint
        } else {
            R.string.player_bitmap_subtitle_size_hint_reset
        },
    ),
    value = stringResource(R.string.player_percent_value, look.bitmapSizePercent),
    onAdjust = { direction, _ -> onChange { it.bitmapResized(direction) } },
    onReset = { onChange { it.copy(bitmapSizePercent = SubtitleLook.DEFAULT_PERCENT) } },
)

/** 字幕的亮度，HDR 画面（[hdr]）和普通画面分开记。 */
@Composable
private fun SubtitleBrightnessItem(
    look: SubtitleLook,
    hdr: Boolean,
    onChange: ((SubtitleLook) -> SubtitleLook) -> Unit,
) {
    val original = look.brightness(hdr) == SubtitleLook.DEFAULT_PERCENT
    AdjustItem(
        title = stringResource(R.string.player_subtitle_brightness),
        hint = stringResource(
            when {
                hdr && original -> R.string.player_subtitle_brightness_hint_hdr
                hdr -> R.string.player_subtitle_brightness_hint_hdr_reset
                original -> R.string.player_subtitle_brightness_hint
                else -> R.string.player_subtitle_brightness_hint_reset
            },
        ),
        value = stringResource(R.string.player_percent_value, look.brightness(hdr)),
        onAdjust = { direction, _ -> onChange { it.brightened(hdr, direction) } },
        onReset = { onChange { it.withBrightness(hdr, SubtitleLook.DEFAULT_PERCENT) } },
    )
}

/** 校正越播越偏的字幕：在前后两处各调准一次，每次调准后按这一行；校正过以后按它取消。 */
@Composable
private fun SubtitleDriftItem(timing: SubtitleTiming, alignment: SubtitleAlignment, onClick: () -> Unit) {
    val corrected = timing.driftPpm != 0
    AdjustItem(
        title = stringResource(R.string.player_subtitle_drift),
        hint = stringResource(
            when {
                corrected -> R.string.player_subtitle_drift_on
                alignment is SubtitleAlignment.First -> R.string.player_subtitle_drift_second
                alignment == SubtitleAlignment.Same -> R.string.player_subtitle_drift_same
                alignment == SubtitleAlignment.TooDifferent -> R.string.player_subtitle_drift_too_different
                else -> R.string.player_subtitle_drift_first
            },
        ),
        value = when {
            corrected -> stringResource(R.string.player_drift_value, formatSubtitleDelay(timing.driftMillisPerHour))
            alignment is SubtitleAlignment.First -> positionText(alignment.positionMillis)
            else -> ""
        },
        onAdjust = null,
        onReset = onClick,
    )
}

/** 按住方向键时系统重复发按键，重复几次以后步子加大。 */
internal fun subtitleDelayStep(repeatCount: Int): Long =
    if (repeatCount < SUBTITLE_DELAY_FAST_AFTER_REPEATS) SUBTITLE_DELAY_STEP_MS else SUBTITLE_DELAY_FAST_STEP_MS

/** 字幕延迟换算成秒，保留一位小数，带正负号：0.0、+0.3、-1.5。 */
internal fun formatSubtitleDelay(delayMillis: Long): String = formatDelay(delayMillis, "%.1f")

private const val SUBTITLE_DELAY_STEP_MS = 100L
private const val SUBTITLE_DELAY_FAST_STEP_MS = 500L
private const val SUBTITLE_DELAY_FAST_AFTER_REPEATS = 10
