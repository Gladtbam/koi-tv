package io.github.gladtbam.koi.feature.player

import androidx.media3.exoplayer.ExoPlayer
import io.github.gladtbam.koi.core.model.FilmParts
import io.github.gladtbam.koi.core.model.PlayMethod
import io.github.gladtbam.koi.core.model.PlaybackSource
import io.github.gladtbam.koi.player.engine.KoiPlayback
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** 停在出错的提示上，或者已经结束了，不会自己再播起来。 */
internal val PlayerUiState.isStopped: Boolean
    get() = when (this) {
        PlayerUiState.Loading -> false
        is PlayerUiState.Ready -> error != null
        is PlayerUiState.Failed, PlayerUiState.Finished -> true
    }

/** 播放页现在的情况，由播放页的各个部分共用：界面状态、正在用的播放器、正在播的条目。只在主线程上用。 */
internal class PlayerStage {
    val ui = MutableStateFlow<PlayerUiState>(PlayerUiState.Loading)

    /** 开始播放前为 null。 */
    val playback = MutableStateFlow<KoiPlayback?>(null)

    /** 正在播的条目；还没开始播放时为 null。换一集时加载好了才整个换掉，加载期间还是上一集的。 */
    var playing: PlayingItem? = null

    /** 正在播的地址和怎么播；还没开始播放时为 null。 */
    var source: PlaybackSource? = null

    /** 正在播分段影片（CD1、CD2……）时，它的每一段。 */
    var filmParts: FilmParts? = null

    /** 正在播分段影片，而且后面还有别的段。 */
    val hasNextPart: Boolean get() = filmParts?.next(playing?.id.orEmpty()) != null

    /**
     * 最近一次播放中的界面状态。一集播完时界面先变成 [PlayerUiState.Finished]，之后才放掉播放器、报告播放结束，
     * 那时还要知道放的是哪一集、用的哪条音轨和字幕。
     */
    private var lastReady: PlayerUiState.Ready? = null

    val player: ExoPlayer? get() = playback.value?.player

    /** 正在播的是服务器转出来的。 */
    val isServerStream: Boolean get() = source?.method?.let { it != PlayMethod.DIRECT_PLAY } == true

    val ready: PlayerUiState.Ready? get() = ui.value as? PlayerUiState.Ready

    /** 正在播放的这一集的界面状态；已经变成 Finished 时用播完前的那个。 */
    val readyForCurrentItem: PlayerUiState.Ready? get() = ready ?: lastReady?.takeIf { it.item.id == playing?.id }

    fun show(state: PlayerUiState.Ready) {
        ui.value = state
        lastReady = state
    }

    /** 正在加载、已经结束时不改。 */
    fun update(transform: (PlayerUiState.Ready) -> PlayerUiState.Ready) {
        ui.update { if (it is PlayerUiState.Ready) transform(it) else it }
        ready?.let { lastReady = it }
    }
}
