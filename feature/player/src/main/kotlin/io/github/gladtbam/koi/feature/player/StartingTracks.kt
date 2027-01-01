package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.data.AutomaticTracks
import io.github.gladtbam.koi.core.data.PlaybackSettings
import io.github.gladtbam.koi.core.data.TrackPreference
import io.github.gladtbam.koi.core.data.secondarySubtitleIn
import io.github.gladtbam.koi.core.data.subtitles.withLocalSubtitles
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.PlaybackRequest
import io.github.gladtbam.koi.core.model.initialAudio
import io.github.gladtbam.koi.core.model.initialSubtitle

/** 开始播放时用哪几条轨道，都是服务器的序号；字幕为 null 表示不显示。 */
internal data class StartingTracks(
    val audio: Int?,
    val subtitle: Int?,
    /** 同时显示的第二条字幕。 */
    val secondary: Int?,
    /** 不算从手机传来的字幕时会自动选的那条，见 [PlayingItem.automaticSubtitle]。 */
    val fileSubtitle: Int?,
    /** 音轨、字幕是用户特意选的，接下来几集也照着选。 */
    val audioPicked: Boolean,
    val subtitlePicked: Boolean,
    /** 为这部剧记下的。 */
    val remembered: TrackPreference? = null,
) {
    companion object {
        /**
         * [request] 里没指定的按 [AutomaticTracks] 选。[version] 已经加上了从手机传来的字幕，[localSubtitle] 是其中上次用着的；
         * [remembered] 是为这部剧选过的。字幕跟着这次要播的音轨选，播放中换音轨不再重新选，用户没动过的字幕不会自己开关。
         *
         * 手机上点播时总会带着轨道：既不是 Koi 会选的、也不是服务器默认的，才是用户特意选的。
         */
        fun choose(
            request: PlaybackRequest,
            version: MediaVersion,
            localSubtitle: Int?,
            remembered: TrackPreference?,
            settings: PlaybackSettings,
        ): StartingTracks {
            val automatic = AutomaticTracks(listOfNotNull(remembered), settings, localSubtitle)
            val automaticAudio = automatic.audio(version)
            val audio = request.audioStreamIndex ?: automaticAudio
            val automaticSubtitle = automatic.subtitle(version, audio)
            val subtitle = when (val index = request.subtitleStreamIndex) {
                null -> automaticSubtitle
                PlaybackRequest.SUBTITLES_OFF -> null
                else -> index
            }
            return StartingTracks(
                audio = audio,
                subtitle = subtitle,
                secondary = remembered?.secondarySubtitleIn(version.withLocalSubtitles(emptyList()), subtitle),
                fileSubtitle = automatic.fileSubtitle(version, audio),
                audioPicked = audio != null && audio != automaticAudio && audio != version.initialAudio(),
                subtitlePicked = subtitle != automaticSubtitle && subtitle != version.initialSubtitle(),
                remembered = remembered,
            )
        }
    }
}
