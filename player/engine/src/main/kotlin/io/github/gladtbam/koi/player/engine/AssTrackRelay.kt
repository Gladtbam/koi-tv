package io.github.gladtbam.koi.player.engine

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import io.github.peerless2012.ass.media.AssHandler

/**
 * 把播放器的事件转给 libass-android。它按第一个选中的 ASS 轨道定当前字幕，第二条字幕也被播放器标成选中，
 * 所以不让它直接听播放器，由这里转一手，轨道里去掉第二条。它听的就是下面这几个回调。
 */
internal class AssTrackRelay(
    private val player: ExoPlayer,
    private val ass: AssHandler,
    private val trackSelector: KoiTrackSelector,
    private val parsers: KoiAssSubtitleParserFactory,
) : Player.Listener {

    /** [AssHandler.init] 之后调用。 */
    fun start() {
        player.removeListener(ass)
        player.addListener(this)
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) =
        ass.onMediaItemTransition(mediaItem, reason)

    override fun onTracksChanged(tracks: Tracks) =
        select(trackSelector.withoutSecondary(tracks, player.trackSelectionParameters))

    override fun onSurfaceSizeChanged(width: Int, height: Int) = ass.onSurfaceSizeChanged(width, height)

    override fun onVideoSizeChanged(videoSize: VideoSize) = ass.onVideoSizeChanged(videoSize)

    /** 换成 [tracks] 里选中的字幕。 */
    private fun select(tracks: Tracks) {
        // 它在这里遍历轨道表，读字幕的线程正好往里加时会抛异常；加一条只是一瞬间，再来一次就好
        for (attempt in 1..SELECT_ATTEMPTS) {
            try {
                ass.onTracksChanged(tracks)
                break
            } catch (e: ConcurrentModificationException) {
                if (attempt == SELECT_ATTEMPTS) throw e
            }
        }
        // 和它的选法一致：第一组选中的 ASS 字幕
        val selected = tracks.groups.firstOrNull { group ->
            group.isSelected && (0 until group.length).any { group.getTrackFormat(it).isAss }
        }
        parsers.select(selected?.getTrackFormat(0)?.id)
    }

    private companion object {
        const val SELECT_ATTEMPTS = 5
    }
}
