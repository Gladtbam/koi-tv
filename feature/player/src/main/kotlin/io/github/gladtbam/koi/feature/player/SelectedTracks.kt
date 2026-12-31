package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.SubtitleTrack
import io.github.gladtbam.koi.player.engine.PlayerTrack
import io.github.gladtbam.koi.player.engine.TrackLayout
import io.github.gladtbam.koi.player.engine.TrackMatch
import io.github.gladtbam.koi.player.engine.TrackMatcher

/** 正在播的是哪几条轨道，见 [SelectedTracks]。换播放方式、加字幕的部分只用到这些。 */
internal interface CurrentTracks {
    /** 服务器的轨道对应到现在的播放器里的哪条。 */
    val match: TrackMatch

    /** 现在播的音轨，音轨放不了时为 null。 */
    val audio: Int?

    /** 选的音轨，放不了时、还没读出文件里的轨道时也算。 */
    val chosenAudio: Int?

    /** 现在显示的字幕。 */
    val subtitle: Int?

    /** 同时显示的第二条字幕。 */
    val secondary: Int?

    /** 在现在的播放器上换音轨。想要的音轨不能播时交给播放器自己选，总比没有声音好。 */
    fun applyAudio(index: Int?)

    /** 不是用户选的，换成 [index]，不记下；null 是关掉。 */
    fun showSubtitle(index: Int?)

    fun closeSecondary()
}

/**
 * 正在播的音轨和字幕。界面上用服务器的序号，这里对应到播放器里的轨道。
 *
 * 新的播放器读出文件里的轨道之前没法选，先记下想要哪条（[want]），读出来（[onTracks]）再设上；
 * 这之前 [audio]、[subtitle]、[secondary] 就是想要的那条，这时选的字幕也先记下。只在主线程上用。
 */
internal class SelectedTracks(
    private val stage: PlayerStage,
    private val choices: TrackChoices,
    private val engine: Engine,
    /** 直接播放时，设备解不了的音轨能不能请服务器转。 */
    private val canSwitchViaServer: () -> Boolean,
    /** 播放器选中的音轨或字幕变了，参数表示变的有没有字幕。 */
    private val onChanged: (subtitleChanged: Boolean) -> Unit,
) : CurrentTracks {
    /** 现在的播放器；没有播放器时什么都不做。 */
    interface Engine {
        /** null 时交给播放器自己选。 */
        fun selectAudio(track: PlayerTrack?)

        /** null 时关闭字幕。 */
        fun selectSubtitle(track: PlayerTrack?)

        /** [track] 是服务器的第 [index] 条，null 时只显示一条。没有播放器时返回 false。 */
        fun selectSecondary(track: PlayerTrack?, index: Int?): Boolean
    }

    private data class Wanted(val audio: Int? = null, val subtitle: Int? = null, val secondary: Int? = null)

    private var wanted = Wanted()

    /** 想要的已经设到播放器上了，之后以播放器实际选中的为准。 */
    private var applied = false

    override var match = NO_TRACKS
        private set

    override val audio: Int? get() = if (applied) stage.ready?.selectedAudio else wanted.audio

    override val subtitle: Int? get() = if (applied) stage.ready?.selectedSubtitle else wanted.subtitle

    override val secondary: Int? get() = if (applied) stage.ready?.selectedSecondarySubtitle else wanted.secondary

    override val chosenAudio: Int? get() = if (applied) {
        stage.ready?.selectedAudio ?: wanted.audio
    } else {
        wanted.audio ?: stage.ready?.selectedAudio
    }

    /** 下一个播放器用这几条。 */
    fun want(audio: Int?, subtitle: Int?, secondary: Int?) {
        wanted = Wanted(audio, subtitle, secondary)
    }

    /** 下一个播放器还用现在这几条。 */
    fun wantCurrent() {
        if (!applied) return
        stage.ready?.let { want(it.selectedAudio, it.selectedSubtitle, it.selectedSecondarySubtitle) }
    }

    /** 新建了播放器，还没读出文件里的轨道。 */
    fun onNewPlayer() {
        match = NO_TRACKS
        applied = false
    }

    /** 播放器读出了轨道，或者选中的变了。[tracks] 里第二条字幕不能标成选中。 */
    fun onTracks(tracks: List<PlayerTrack>) {
        val version = stage.playing?.version ?: return
        val layout = if (stage.isServerStream) {
            TrackLayout.ServerStream(stage.source?.audioIndex)
        } else {
            TrackLayout.OriginalFile
        }
        match = TrackMatcher.match(version, tracks, layout)
        if (!applied) {
            applied = true
            applyAudio(wanted.audio)
            applySubtitle(wanted.subtitle)
            applySecondary(wanted.secondary)
        }
        val before = stage.ready
        stage.update {
            it.copy(
                audioOptions = audioOptions(version),
                subtitleOptions = subtitleOptions(version, match),
                selectedAudio = selectedAudio(match),
                selectedSubtitle = selectedSubtitle(match),
            )
        }
        val after = stage.ready
        val subtitleChanged = before?.selectedSubtitle != after?.selectedSubtitle || isAnother(
            before?.shownSubtitle,
            after?.shownSubtitle,
        )
        if (subtitleChanged || before?.selectedAudio != after?.selectedAudio) onChanged(subtitleChanged)
    }

    private val PlayerUiState.Ready.shownSubtitle: SubtitleTrack?
        get() = subtitleOptions.firstOrNull { it.track.index == selectedSubtitle }?.track

    /** 服务器上多了、少了字幕后，同一个序号可能是另一条了。 */
    private fun isAnother(before: SubtitleTrack?, after: SubtitleTrack?) =
        before != null && after != null && before != after

    fun audioOptions(version: MediaVersion): List<AudioOption> =
        audioOptions(version, match, stage.isServerStream, canSwitchViaServer())

    /** 用户选了字幕，按剧记下。[index] 为 null 时关闭字幕。关掉字幕、或者换成了第二条那条时，第二条也关掉。 */
    fun selectSubtitle(index: Int?) {
        stage.playing?.let { choices.subtitle(it, index) }
        val secondary = secondary
        showSubtitle(index)
        if (secondary != null && (index == null || index == secondary)) selectSecondary(null)
    }

    /** 用户选了同时显示的第二条字幕，按剧记下。[index] 为 null 时只显示一条。 */
    fun selectSecondary(index: Int?) {
        stage.playing?.let { choices.secondarySubtitle(it, index) }
        wanted = wanted.copy(secondary = index)
        applySecondary(index)
    }

    override fun showSubtitle(index: Int?) {
        wanted = wanted.copy(subtitle = index)
        applySubtitle(index)
    }

    override fun closeSecondary() {
        wanted = wanted.copy(secondary = null)
        applySecondary(null)
    }

    override fun applyAudio(index: Int?) = engine.selectAudio(index?.let { match.audio[it] }?.takeIf { it.supported })

    /** 想要的字幕不能显示时关掉字幕，不让播放器换成别的语言。 */
    private fun applySubtitle(index: Int?) = engine.selectSubtitle(playable(index))

    /** 第二条字幕不能显示时就不显示。 */
    private fun applySecondary(index: Int?) {
        val track = playable(index)
        val shown = index.takeIf { track != null }
        if (!engine.selectSecondary(track, shown)) return
        stage.update { it.copy(selectedSecondarySubtitle = shown) }
    }

    private fun playable(subtitle: Int?): PlayerTrack? = subtitle?.let { match.subtitles[it] }?.takeIf { it.supported }

    private companion object {
        val NO_TRACKS = TrackMatch(emptyMap(), emptyMap())
    }
}
