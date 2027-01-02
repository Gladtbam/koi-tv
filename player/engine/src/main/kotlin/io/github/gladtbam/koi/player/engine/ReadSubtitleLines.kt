package io.github.gladtbam.koi.player.engine

import androidx.media3.common.C
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import io.github.gladtbam.koi.core.model.SubtitleTiming
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 已经读到的字幕句子：上一句、下一句在哪，外挂字幕怎么和内封的对上。[delay] 是第一条字幕的延迟。 */
internal class ReadSubtitleLines(
    private val player: ExoPlayer,
    private val cueTimeline: CueTimeline,
    private val assTracks: KoiAssSubtitleParserFactory,
    private val delay: SubtitleDelay,
    /** 去掉第二条字幕的选中标记，见 [KoiPlayback.primaryTracks]。 */
    private val primary: (Tracks) -> Tracks,
) {
    /**
     * 当前字幕（第一条）的上一句或下一句（[next]）开始时视频播到哪，略微提前一点。上一句是用来重听的：
     * 这句已经说了一会儿时就是这句。没有显示字幕、附近没有别的句子、或者那里还没读到时返回 null。
     * ASS 只看对白，不算特效字。在主线程上调用，在后台线程上找。
     */
    @androidx.annotation.OptIn(UnstableApi::class)
    suspend fun position(next: Boolean): Long? {
        val group = primary(player.currentTracks).groups.firstOrNull {
            it.type == C.TRACK_TYPE_TEXT && it.isSelected
        } ?: return null
        val formatId = group.getTrackFormat(0).id
        val timing = delay.timing
        val position = timing.subtitleUsAt(player.currentPosition * 1000) / 1000
        return withContext(Dispatchers.Default) {
            val lines = subtitleLines(formatId)
            val start = if (next) lines?.next(position) else lines?.previous(position)
            start?.let { (timing.videoUsAt(it * 1000) / 1000 - LINE_LEAD_MILLIS).coerceAtLeast(0) }
        }
    }

    /** ID 为 [formatId] 的字幕已经读到的句子。服务器说是 ASS、给的却是 SUP 时 libass 里是空的，所以先看 Media3 解析出来的。 */
    private fun subtitleLines(formatId: String?): SubtitleLines? =
        cueTimeline.lines(formatId) ?: assTracks.track(formatId)?.let(AssDialogue::lines)

    private val comparison = SubtitleComparison { subtitleLines(it)?.starts }

    /**
     * 当前字幕（第一条）是外挂的时，要怎么错开才和片子里的内封字幕对得上。当前字幕不是外挂的、片子里没有字幕、
     * 读到的还不够多或者看不准时返回 null。只用已经读到的，不另外向服务器要。在主线程上调用，在后台线程上算。
     */
    @androidx.annotation.OptIn(UnstableApi::class)
    suspend fun timingOfEmbedded(): SubtitleTiming? {
        val ids = { tracks: Tracks, selected: Boolean ->
            tracks.groups.filter {
                it.type == C.TRACK_TYPE_TEXT && (!selected || it.isSelected)
            }.mapNotNull { it.getTrackFormat(0).id }
        }
        val shown =
            ids(primary(player.currentTracks), true).firstOrNull()?.takeIf(TrackMatcher::isExternal)
                ?: return null
        val embedded = ids(player.currentTracks, false).filterNot(TrackMatcher::isExternal).ifEmpty { return null }
        // 往回跳过的话，后面还有读过的句子，不看
        val window = player.currentPosition - SubtitleComparison.WINDOW_MS..player.bufferedPosition
        return withContext(Dispatchers.Default) { comparison.fit(shown, embedded, window) }
    }

    private companion object {
        /** 跳到一句字幕时提前这么多，免得第一个字听不全。 */
        const val LINE_LEAD_MILLIS = 150L
    }
}
