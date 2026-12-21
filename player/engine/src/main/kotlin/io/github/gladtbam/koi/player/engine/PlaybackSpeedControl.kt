package io.github.gladtbam.koi.player.engine

import androidx.annotation.OptIn
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer

/**
 * 播放速度。直通给功放或电视的压缩音频（AC-3、E-AC-3、DTS、TrueHD）不能变速：Media3 的音频输出遇到它们会把速度改回 1。
 * 所以速度不是 1 时先不让直通（见 [passthroughAllowed]），重新选一次轨道，音频改由 FFmpeg 解码成 PCM 再变速；
 * 改回 1 时恢复直通。换渲染器要从当前位置重新读一小段音频，声音会停顿一下。
 *
 * 先创建（渲染器要用 [passthroughAllowed]），播放器建好后 [attach]。在主线程上用。
 */
@OptIn(UnstableApi::class)
internal class PlaybackSpeedControl(private val trackSelector: KoiTrackSelector) {

    /** 压缩音频能不能直通，播放线程上的渲染器读它。 */
    @Volatile
    var passthroughAllowed: Boolean = true
        private set

    /** 要的速度；实际速度看播放器的 playbackParameters，音轨只能直通时会是 1。 */
    var requested: Float = 1f
        private set

    private var player: ExoPlayer? = null
    private var reapplied = false

    private val listener = object : Player.Listener {
        override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
            // 换成解码之前，直通的音频输出可能先把速度改回 1：换好后再设一次。只补一次，
            // 这条音轨解不了（只能直通）时速度就停在 1
            if (playbackParameters.speed != requested && requested != 1f && !reapplied) {
                reapplied = true
                player?.setPlaybackSpeed(requested)
            }
        }
    }

    fun attach(player: ExoPlayer) {
        this.player = player
        player.addListener(listener)
    }

    fun release() {
        player?.removeListener(listener)
        player = null
    }

    fun set(speed: Float) {
        val player = player ?: return
        requested = speed
        reapplied = false
        val allow = speed == 1f
        if (passthroughAllowed != allow) {
            passthroughAllowed = allow
            trackSelector.reselect()
        }
        player.setPlaybackSpeed(speed)
    }
}
