package io.github.gladtbam.koi.player.engine

import android.content.Context
import android.view.View
import androidx.media3.exoplayer.ExoPlayer
import io.github.peerless2012.ass.media.AssHandler
import io.github.peerless2012.ass.media.widget.AssSubtitleView

/** 一次播放用的播放器，以及它的 ASS 字幕渲染。用完调用 [release]。 */
class KoiPlayback internal constructor(
    val player: ExoPlayer,
    private val assHandler: AssHandler,
) {
    /**
     * 叠在视频上的 ASS 字幕层，每次调用都新建一个。要放在和视频画面一样大的位置：
     * libass 按这个 View 的像素尺寸排版，字幕的位置和大小才和画面对得上。
     */
    fun createAssSubtitleView(context: Context): View = AssSubtitleView(context, assHandler)

    fun release() {
        // 先停播放器，字幕渲染不再收到新的时间，再释放 libass
        player.release()
        assHandler.release()
    }
}
