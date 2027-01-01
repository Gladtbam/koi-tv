package io.github.gladtbam.koi.feature.player

/** 控制栏的进度条和左边的播放按钮做什么，普通播放和投屏都用它。 */
internal class TransportActions(
    /** 焦点在进度条上时按左右键。 */
    val onScrub: (forward: Boolean, repeatCount: Int) -> Unit,
    /** 焦点在进度条上时按确认键。 */
    val onSeekBarCenter: () -> Unit,
    val onTogglePlay: () -> Unit,
    val onStop: () -> Unit,
    val onSeekBy: (forward: Boolean, stepMillis: Long) -> Unit,
    val onPreviousEpisode: () -> Unit,
    val onNextEpisode: () -> Unit,
)

/** 快进快退和拖动进度都交给 [scrubber]，这两个页面一样。 */
internal fun transportActions(
    scrubber: Scrubber,
    onScrub: (forward: Boolean, repeatCount: Int) -> Unit,
    onTogglePlay: () -> Unit,
    onStop: () -> Unit,
    onPreviousEpisode: () -> Unit = {},
    onNextEpisode: () -> Unit = {},
) = TransportActions(
    onScrub = onScrub,
    onSeekBarCenter = { if (scrubber.target != null) scrubber.commit() else onTogglePlay() },
    onTogglePlay = onTogglePlay,
    onStop = onStop,
    onSeekBy = scrubber::seekBy,
    onPreviousEpisode = onPreviousEpisode,
    onNextEpisode = onNextEpisode,
)
