package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.data.lan.LanPageController
import io.github.gladtbam.koi.core.data.subtitles.LocalSubtitle
import io.github.gladtbam.koi.core.model.RemoteSubtitle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** 见 [SubtitleActions]：选第二条、调时间、跳到某一句、在线搜索，以及从手机添加。 */
internal class SubtitleControls(
    private val stage: PlayerStage,
    private val tracks: SelectedTracks,
    private val timing: SubtitleSync,
    private val remote: RemoteSubtitleFetcher,
    private val files: SubtitleFiles,
    private val page: LanPageController,
    private val lines: SubtitleLineSeek,
    /** 没有播放器时为 null。 */
    private val positionMillis: () -> Long?,
) : SubtitleActions {
    override fun selectSecondary(index: Int?) = tracks.selectSecondary(index)

    override fun updateDelay(transform: (Long) -> Long) = timing.update(transform)

    override fun align() {
        positionMillis()?.let(timing::alignByHand)
    }

    override fun seekToLine(next: Boolean) = lines.seek(next)

    override fun search(language: String) {
        if (stage.ready?.remoteSubtitlesAllowed != true) return
        stage.playing?.let { remote.search(it, language) }
    }

    override fun download(subtitle: RemoteSubtitle) {
        stage.playing?.let { remote.download(it, subtitle) }
    }

    override fun openPage() = page.start()

    override fun closePage() = page.stop()

    override fun delete(subtitle: LocalSubtitle) = files.delete(subtitle)
}

/** 见 [SubtitleActions.seekToLine]。 */
internal class SubtitleLineSeek(private val scope: CoroutineScope, private val host: Host) {
    interface Host {
        /** 现在的播放器；没有时为 null。 */
        val player: Any?
        val positionMillis: Long

        /** 上一句或下一句（[next]）字幕从哪里开始，没有或者还没读到时为 null。 */
        suspend fun linePosition(next: Boolean): Long?

        fun seekTo(positionMillis: Long)

        /** 没有下一句。 */
        fun onNone()
    }

    private var job: Job? = null

    fun seek(next: Boolean) {
        val player = host.player ?: return
        job?.cancel()
        job = scope.launch {
            val target = host.linePosition(next)
            // 找的时候换了播放器
            if (host.player !== player) return@launch
            when {
                target != null -> host.seekTo(target)
                next -> host.onNone()
                else -> host.seekTo((host.positionMillis - REPLAY_FALLBACK_MS).coerceAtLeast(0))
            }
        }
    }

    companion object {
        /** 找不到上一句字幕时后退这么多。 */
        const val REPLAY_FALLBACK_MS = 5_000L
    }
}
