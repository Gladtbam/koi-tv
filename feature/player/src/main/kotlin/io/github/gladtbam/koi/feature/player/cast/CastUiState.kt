package io.github.gladtbam.koi.feature.player.cast

import io.github.gladtbam.koi.feature.player.AudioOption
import io.github.gladtbam.koi.feature.player.PlayerError
import io.github.gladtbam.koi.feature.player.SubtitleOption

/** 投屏播放页的状态。轨道的序号是它在文件里同类轨道中的位置。 */
data class CastUiState(
    /** 手机给的标题；没给时为 null。 */
    val title: String? = null,
    val isPlaying: Boolean = false,
    /** 没暂停，见 PlayerUiState.Ready 的同名项。 */
    val wantsToPlay: Boolean = true,
    val isBuffering: Boolean = true,
    val audioOptions: List<AudioOption> = emptyList(),
    val subtitleOptions: List<SubtitleOption> = emptyList(),
    val selectedAudio: Int? = null,
    /** null 表示没有显示字幕。 */
    val selectedSubtitle: Int? = null,
    val error: PlayerError? = null,
    /** 退出播放页。 */
    val finished: Boolean = false,
)

/** 投屏播放页上能做的操作。 */
interface CastActions {
    fun play()

    fun pause()

    fun togglePlay()

    fun seekTo(positionMillis: Long)

    fun selectAudio(index: Int)

    /** [index] 为 null 时关闭字幕。 */
    fun selectSubtitle(index: Int?)

    /** 出错后重试。 */
    fun retry()
}
