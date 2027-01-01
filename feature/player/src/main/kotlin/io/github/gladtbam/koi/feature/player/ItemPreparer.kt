package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.data.FontRulesRepository
import io.github.gladtbam.koi.core.data.PlaybackMemoryRepository
import io.github.gladtbam.koi.core.data.PlaybackSettings
import io.github.gladtbam.koi.core.data.ServerPlaybackSettings
import io.github.gladtbam.koi.core.data.TrackOrders
import io.github.gladtbam.koi.core.data.VersionChooser
import io.github.gladtbam.koi.core.data.subtitles.LocalSubtitles
import io.github.gladtbam.koi.core.data.subtitles.SubtitleItem
import io.github.gladtbam.koi.core.data.subtitles.withLocalSubtitles
import io.github.gladtbam.koi.core.data.trackPreferenceGroup
import io.github.gladtbam.koi.core.fonts.SubstituteRules
import io.github.gladtbam.koi.core.model.FilmParts
import io.github.gladtbam.koi.core.model.ItemDetail
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.PlaybackRequest
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import javax.inject.Inject
import kotlinx.coroutines.flow.first

/** 开始播放前准备好的：放哪个版本、哪几条轨道，以及按剧、按文件记住的。 */
internal class StartingItem(
    val playing: PlayingItem,
    val tracks: StartingTracks,
    val settings: PlaybackSettings,
    /** 缺字体时的替代规则，交给 libass。 */
    val substituteRules: SubstituteRules,
)

/** 开始播放一个条目之前，读好要用的设置和记住的选择。 */
class ItemPreparer @Inject constructor(
    private val library: MediaLibraryService,
    private val versionChooser: VersionChooser,
    private val localSubtitles: LocalSubtitles,
    private val settings: ServerPlaybackSettings,
    private val memory: PlaybackMemoryRepository,
    private val fontRules: FontRulesRepository,
    private val trackOrders: TrackOrders,
) {
    /**
     * 按 [request] 播 [detail]；[plans] 决定自动选版本时按什么画质，[choices] 里刚选的轨道等存好才读。
     * [previous] 是上一集：同一部剧里换集时，按剧记的几项照它的，不用重新读，刚选的可能还没存完。
     * 没有能播的版本时返回 null。
     */
    internal suspend fun prepare(
        session: Session,
        detail: ItemDetail,
        request: PlaybackRequest,
        plans: PlayPlans,
        choices: TrackChoices,
        previous: PlayingItem?,
    ): StartingItem? {
        val requested = detail.versions.firstOrNull { it.id == request.mediaSourceId }
        val fileVersion =
            (requested ?: versionChooser.choose(session, detail, plans.qualityFor(session), plans.qualityPicked))
                // 详情页带过来的已经加上了传来的字幕，先去掉：下面按服务器的字幕选
                ?.withLocalSubtitles(emptyList())
                ?: return null
        val uploaded = localSubtitles.load(SubtitleItem(session.server.id, detail.item.id))
        val version = fileVersion.withLocalSubtitles(uploaded.files)
        val rules = fontRules.rules.first()
        choices.awaitSaved()
        val group = detail.item.trackPreferenceGroup
        val settings = settings.of(session)
        val tracks = StartingTracks.choose(
            request,
            version,
            uploaded.selected?.trackIndex,
            memory.trackPreference(session, group),
            settings,
        )
        val sameSeries = previous?.takeIf { it.group == group }
        val playing = PlayingItem(
            session = session,
            item = detail.item,
            version = version,
            localSubtitles = uploaded,
            trackOrder = trackOrders.of(settings.languages),
            automaticSubtitle = tracks.fileSubtitle,
            pictureSize = sameSeries?.pictureSize ?: memory.pictureSize(session, group),
            videoDecoding = sameSeries?.videoDecoding ?: memory.videoDecoding(session, group),
            stereoSide = sameSeries?.stereoSide ?: memory.stereoSide(session, group),
            volumeBoostDb = sameSeries?.volumeBoostDb ?: memory.volumeBoostDb(session, group),
            loudness = sameSeries?.loudness ?: memory.loudness(session, group),
            subtitleTimings = memory.subtitleTimings(session, detail.item, version, sameSeries, tracks.subtitle),
        )
        return StartingItem(playing, tracks, settings, rules)
    }

    /**
     * 要播的 [detail] 是分段影片时读好它的每一段，记在 [stage] 里。返回实际该播的：接着上次看时，上次可能看到了后面的某一段。
     * 读不到时只放第一段。一起看时（[inGroup]）照组的播放列表放，只在报告进度时用到分段：
     * 放完第一段不算看完整部片。
     */
    internal suspend fun findParts(
        stage: PlayerStage,
        session: Session,
        detail: ItemDetail,
        request: PlaybackRequest,
        inGroup: Boolean,
    ): PlaybackRequest {
        if (stage.filmParts?.contains(detail.item.id) == true) return request
        stage.filmParts = null
        if (detail.partCount <= 1) return request
        val others = (library.additionalParts(session, detail.item.id) as? ServerResult.Success)?.value.orEmpty()
        if (others.isEmpty()) return request
        val parts = FilmParts(detail, others)
        stage.filmParts = parts
        return if (inGroup) request else parts.resume(request)
    }
}
