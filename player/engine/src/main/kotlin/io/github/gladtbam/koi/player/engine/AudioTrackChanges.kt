package io.github.gladtbam.koi.player.engine

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi

/** 播放中换了音轨时调用 [onChange]，刚开始播放时选上的那一条不算。 */
internal class AudioTrackChanges(private val onChange: () -> Unit) : Player.Listener {
    private var selected: String? = null

    override fun onTracksChanged(tracks: Tracks) = onSelected(tracks.selectedAudioId())

    fun onSelected(id: String?) {
        if (id == null) return
        if (selected != null && selected != id) onChange()
        selected = id
    }

    @OptIn(UnstableApi::class)
    private fun Tracks.selectedAudioId(): String? =
        groups.firstOrNull { it.type == C.TRACK_TYPE_AUDIO && it.isSelected }?.mediaTrackGroup?.id
}
