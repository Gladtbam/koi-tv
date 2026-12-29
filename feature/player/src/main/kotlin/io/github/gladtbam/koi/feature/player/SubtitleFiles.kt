package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.data.closestIn
import io.github.gladtbam.koi.core.data.subtitles.ItemSubtitles
import io.github.gladtbam.koi.core.data.subtitles.LocalSubtitle
import io.github.gladtbam.koi.core.data.subtitles.LocalSubtitles
import io.github.gladtbam.koi.core.data.subtitles.SubtitleItem
import io.github.gladtbam.koi.core.data.subtitles.SubtitleUpload
import io.github.gladtbam.koi.core.data.traits
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.SubtitleTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** 播放时多出来的字幕文件：从手机传来的，和服务器从字幕网站下载的。到了就从当前位置换上，删掉时换成别的。 */
internal class SubtitleFiles(
    private val stage: PlayerStage,
    /** 应用级的：删完马上退出播放也能删掉文件。 */
    private val applicationScope: CoroutineScope,
    private val localSubtitles: LocalSubtitles,
    private val remoteSubtitles: RemoteSubtitleFetcher,
    private val choices: TrackChoices,
    private val notices: NoticeBoard,
    private val host: Host,
) {
    interface Host {
        /** 现在播的音轨，正在换成别的时是新的那条。 */
        fun currentAudio(): Int?

        fun currentSubtitle(): Int?

        fun currentSecondary(): Int?

        /** 在现在的播放器上换成 [subtitle]，null 是关掉。 */
        fun selectNow(subtitle: Int?)

        fun closeSecondary()

        /** 播放器里的轨道按 [PlayingItem.version] 重新对应。 */
        fun rematchTracks()

        /** 从当前位置换一个播放器接着播。[onFailure] 为 null 时照常提示出了什么错。 */
        fun switchSource(
            audio: Int?,
            subtitle: Int,
            secondary: Int?,
            onSuccess: () -> Unit,
            onFailure: ((ServerError) -> Unit)? = null,
        )
    }

    /**
     * 服务器下载好了一条：换成多了新字幕的 [updated]，从当前位置换一个播放器接着播，字幕选 [track]，并按剧记下。
     * 序号可能变了：音轨和第二条字幕按特征在新的版本里重新找。
     */
    fun useDownloaded(updated: MediaVersion, track: SubtitleTrack) {
        val playing = stage.playing ?: return
        val old = playing.version
        val audio = host.currentAudio()
        val newAudio = audio?.let { index -> old.audioTracks.firstOrNull { it.index == index } }
            ?.traits()?.closestIn(updated.audioTracks)?.index ?: audio
        val newSecondary = host.currentSecondary()
            ?.let { index -> old.subtitleTracks.firstOrNull { it.index == index } }
            ?.traits()?.closestIn(updated.subtitleTracks.filter { it.index != track.index })?.index
        playing.version = updated
        stage.update { it.copy(version = updated) }
        host.switchSource(
            newAudio,
            track.index,
            newSecondary,
            onSuccess = {
                choices.subtitle(playing, track.index)
                remoteSubtitles.clear()
                notices.show(PlayerNotice.SUBTITLE_DOWNLOADED)
            },
            onFailure = { error ->
                playing.version = old
                stage.update { it.copy(version = old) }
                remoteSubtitles.switchFailed(error)
            },
        )
    }

    /** 收到了传来的字幕：从当前位置换上最后一条。传给别的集的（刚换了集）只存着。 */
    suspend fun onUploaded(upload: SubtitleUpload) {
        val added = upload.added.lastOrNull() ?: return
        val playing = stage.playing ?: return
        val old = playing.version

        // 正在换集时 [playing] 还是上一集，不能把它又播起来
        fun isShowing() = stage.ready != null && stage.playing === playing && playing.version === old
        if (!isShowing() || upload.item != SubtitleItem(playing.session.server.id, playing.id)) return
        val files = localSubtitles.load(upload.item)
        if (!isShowing()) return
        val audio = host.currentAudio()
        // 同名的换成了新的一条，序号也换了
        val secondary = host.currentSecondary()?.takeIf { index ->
            !LocalSubtitles.isLocal(index) || files.files.any { it.trackIndex == index }
        }
        use(playing, files)
        host.switchSource(audio, added.trackIndex, secondary, onSuccess = { notices.show(PlayerNotice.SUBTITLE_ADDED) })
    }

    /** 删掉一条传来的字幕。正在用它时换成这一集自动选的字幕。 */
    fun delete(subtitle: LocalSubtitle) {
        val playing = stage.playing ?: return
        val item = SubtitleItem(playing.session.server.id, playing.id)
        val index = subtitle.trackIndex
        val usedAsPrimary = host.currentSubtitle() == index
        val primary = if (usedAsPrimary) playing.automaticSubtitle else host.currentSubtitle()
        // 主字幕换成了第二条那条、或者没有主字幕了，第二条也关掉
        host.currentSecondary()?.let { if (it == index || primary == null || primary == it) host.closeSecondary() }
        if (usedAsPrimary) host.selectNow(primary)
        use(playing, ItemSubtitles(playing.localSubtitles.files - subtitle, selectedId = null))
        // 播放器里还有这条轨道，按新的版本重新对应后就不列出来了
        host.rematchTracks()
        applicationScope.launch { localSubtitles.delete(item, subtitle.id) }
    }

    private fun use(playing: PlayingItem, subtitles: ItemSubtitles) {
        playing.useLocalSubtitles(subtitles)
        stage.update { it.copy(version = playing.version, localSubtitles = subtitles.files) }
    }
}
