package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.data.PlaybackMemoryRepository
import io.github.gladtbam.koi.core.data.subtitles.LocalSubtitles
import io.github.gladtbam.koi.core.data.subtitles.SubtitleItem
import io.github.gladtbam.koi.core.data.traits
import io.github.gladtbam.koi.core.model.SubtitleTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * 把用户选的音轨和字幕按剧记下，下次播放这部剧时照着选。服务器默认给的不记，见 [PlaybackMemoryRepository]。
 * 在应用级的 [scope] 里按选的先后一个个存，选完马上退出也能存上。
 */
internal class TrackChoices(
    private val memory: PlaybackMemoryRepository,
    private val localSubtitles: LocalSubtitles,
    private val scope: CoroutineScope,
) {
    private var job: Job? = null

    fun audio(playing: PlayingItem, index: Int) {
        val track = playing.version.audioTracks.firstOrNull { it.index == index } ?: return
        save { memory.rememberAudio(playing.session, playing.group, track.traits()) }
    }

    /** [index] 为 null 时记下关了字幕。 */
    fun subtitle(playing: PlayingItem, index: Int?) {
        // 传来的字幕只有这一集有，按集记；也不改变这部剧其他集用的字幕
        val local = index?.takeIf(LocalSubtitles::isLocal)
            ?.let { i -> playing.localSubtitles.files.firstOrNull { it.trackIndex == i } ?: return }
        save { localSubtitles.select(SubtitleItem(playing.session.server.id, playing.id), local?.id) }
        if (local != null) return
        val track = index?.let { playing.subtitle(it) ?: return }
        save { memory.rememberSubtitle(playing.session, playing.group, track?.traits()) }
    }

    /** 同时显示的第二条字幕，[index] 为 null 时记下只显示一条。 */
    fun secondarySubtitle(playing: PlayingItem, index: Int?) {
        if (index != null && LocalSubtitles.isLocal(index)) return
        val track = index?.let { playing.subtitle(it) ?: return }
        save { memory.rememberSecondarySubtitle(playing.session, playing.group, track?.traits()) }
    }

    /** 等刚选的都存好，换集时要在读之前调用。 */
    suspend fun awaitSaved() {
        job?.join()
    }

    private fun PlayingItem.subtitle(index: Int): SubtitleTrack? =
        version.subtitleTracks.firstOrNull { it.index == index }

    private fun save(action: suspend () -> Unit) {
        val previous = job
        job = scope.launch {
            previous?.join()
            action()
        }
    }
}
