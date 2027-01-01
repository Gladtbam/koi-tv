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

    /** 这次播放里关掉字幕之前，这部剧是不是本来就关着（只有这一集用了从手机传来的）；没有关过时为 null。 */
    private var wasOff: Boolean? = null

    fun audio(playing: PlayingItem, index: Int) {
        val track = playing.version.audioTracks.firstOrNull { it.index == index } ?: return
        save { memory.rememberAudio(playing.session, playing.group, track.traits()) }
    }

    /** 关掉了字幕，之前显示的是 [shown]，再打开时好恢复。从手机传来的只有这一集有，不按剧记。 */
    fun subtitlesOff(playing: PlayingItem, shown: Int?) {
        val last = shown?.takeUnless(LocalSubtitles::isLocal)?.let { playing.subtitle(it) }?.traits()
        save {
            localSubtitles.select(SubtitleItem(playing.session.server.id, playing.id), null)
            memory.rememberTracks(playing.session, playing.group) {
                if (shown != null) wasOff = it.subtitlesOff
                it.withSubtitlesOff(true, last)
            }
        }
    }

    /** 恢复关掉的字幕：这部剧之后照常显示。恢复的是从手机传来的（[local]）时，其他集和关掉之前一样。 */
    fun subtitlesOn(playing: PlayingItem, local: Boolean) = save {
        val off = if (local) wasOff else false
        // 没有在这次播放里关过，只是显示了从手机传来的：这部剧的不变
        if (off != null) memory.rememberTracks(playing.session, playing.group) { it.withSubtitlesOff(off) }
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
