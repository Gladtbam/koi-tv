package io.github.gladtbam.koi.player.engine

import io.github.peerless2012.ass.AssTrack

/**
 * 去掉一条 ASS 字幕里大得离谱的句子，见 koi_ass_oversized.c：字号、缩放或绘图命令坏成很大的数时，
 * libass 画一帧能用掉几 GB 内存，系统会直接杀掉 Koi。
 *
 * 片子里的字幕边读边交给 libass，所以每次画之前都看一下新读到的；看过的不再看。只在画字幕的线程上用。
 */
internal class OversizedSubtitles {
    private var track: AssTrack? = null
    private var checked = 0

    fun clear(track: AssTrack?) {
        if (track !== this.track) {
            this.track = track
            checked = 0
        }
        if (track != null) checked = track.withNative { nativeClear(it, checked) } ?: 0
    }

    private companion object {
        @JvmStatic
        external fun nativeClear(track: Long, from: Int): Int
    }
}
