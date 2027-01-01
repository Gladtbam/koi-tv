package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.data.VersionChooser
import io.github.gladtbam.koi.core.model.ItemDetail
import io.github.gladtbam.koi.core.model.PlaybackService
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.player.engine.KoiPlayerFactory
import io.github.gladtbam.koi.player.engine.PreloadedVideo

/** 下一项能直接播放时，提前读它的视频开头，见 [NextItemPreparer]。 */
internal class NextVideoPreload(
    private val versions: VersionChooser,
    private val sources: SourceChooser,
    private val plans: PlayPlans,
    private val server: PlaybackService,
    private val players: KoiPlayerFactory,
) {
    suspend fun load(session: Session, detail: ItemDetail): PreloadedVideo? {
        val version = versions.choose(session, detail, plans.qualityFor(session), plans.qualityPicked) ?: return null
        if (!sources.playsDirectly(plans.ahead(session, detail, version))) return null
        val source = server.directPlaySource(session, detail.item.id, version)
        return players.preload(source.url, session.server.baseUrl, source.headers, version.bitrate)
    }
}
