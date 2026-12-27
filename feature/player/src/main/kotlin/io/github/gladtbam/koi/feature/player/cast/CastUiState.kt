package io.github.gladtbam.koi.feature.player.cast

import io.github.gladtbam.koi.feature.player.AudioOption
import io.github.gladtbam.koi.feature.player.PlaybackStatus
import io.github.gladtbam.koi.feature.player.PlayerError
import io.github.gladtbam.koi.feature.player.SubtitleOption

/** 投屏播放页的状态。轨道的序号是它在文件里同类轨道中的位置。 */
data class CastUiState(
    /** 手机给的标题；没给时为 null。 */
    val title: String? = null,
    override val isPlaying: Boolean = false,
    /** 没暂停，见 PlayerUiState.Ready 的同名项。 */
    override val wantsToPlay: Boolean = true,
    override val isBuffering: Boolean = true,
    override val audioOptions: List<AudioOption> = emptyList(),
    override val subtitleOptions: List<SubtitleOption> = emptyList(),
    override val selectedAudio: Int? = null,
    /** null 表示没有显示字幕。 */
    override val selectedSubtitle: Int? = null,
    override val nightMode: Boolean = false,
    override val error: PlayerError? = null,
    /** 耳机断开了，刚停下来。 */
    val headphonesLost: Boolean = false,
    /** 退出播放页。 */
    val finished: Boolean = false,
) : PlaybackStatus
