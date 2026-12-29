package io.github.gladtbam.koi.player.engine

import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.trackselection.ExoTrackSelection
import androidx.media3.exoplayer.trackselection.MappingTrackSelector

/**
 * Media3 的选轨，外加给第二个字幕渲染器选第二条字幕。
 *
 * Media3 每种轨道只选一条，字幕轨道也都归第一个字幕渲染器。第二个字幕渲染器报的是自己的轨道类型
 * [SECONDARY_TEXT_TRACK_TYPE]，选字幕的覆盖设置和"关闭字幕"都碰不到它；这里在 Media3 选完以后，
 * 把 [setSecondaryTextGroup] 给的那组轨道交给它。
 *
 * 播放器的 `Tracks` 里，这一组也会标成选中。libass-android 按第一个选中的 ASS 轨道定"当前字幕"，
 * 界面和播放信息也按选中的算第一条字幕，所以它们拿到的都要先经过 [withoutSecondary]。
 */
@UnstableApi
internal class KoiTrackSelector(context: Context) : DefaultTrackSelector(context) {

    @Volatile
    private var secondaryGroup: TrackGroup? = null

    /** 渲染器能处理的格式变了（比如变速时不再直通音频）：参数没变，让播放器重新选一次轨道。 */
    fun reselect() = invalidate(parameters)

    /** 在主线程上调用。[group] 为 null 时不显示第二条。 */
    fun setSecondaryTextGroup(group: TrackGroup?) {
        if (secondaryGroup == group) return
        secondaryGroup = group
        // 参数没变，只是让播放器重新选一次
        invalidate(parameters)
    }

    /** 我们加的外挂字幕里标记是 [subtitleId] 的那条，现在是不是第二条字幕。 */
    fun isSecondary(subtitleId: String?): Boolean {
        // 和视频合在一起后，格式 ID 前面多了“第几个来源:”
        val shown = secondaryGroup?.getFormat(0)?.id ?: return false
        return subtitleId != null && (shown == subtitleId || shown.endsWith(":$subtitleId"))
    }

    override fun selectAllTracks(
        definitions: Array<ExoTrackSelection.Definition?>,
        mappedTrackInfo: MappingTrackSelector.MappedTrackInfo,
        rendererFormatSupports: Array<Array<IntArray>>,
        rendererMixedMimeTypeAdaptationSupports: IntArray,
        params: Parameters,
    ) {
        super.selectAllTracks(
            definitions,
            mappedTrackInfo,
            rendererFormatSupports,
            rendererMixedMimeTypeAdaptationSupports,
            params,
        )
        val group = secondaryGroup ?: return
        val renderer = (0 until mappedTrackInfo.rendererCount)
            .firstOrNull { mappedTrackInfo.getRendererType(it) == SECONDARY_TEXT_TRACK_TYPE } ?: return
        // 这个片子里没有这组（换了片子还没来得及改）
        val exists =
            (0 until mappedTrackInfo.rendererCount).any {
                mappedTrackInfo.getTrackGroups(it).indexOf(group) != C.INDEX_UNSET
            }
        if (!exists) return
        // 同一组轨道不能交给两个渲染器。第一条字幕的覆盖设置在这之后才生效，所以按它算第一条是哪组
        val primaryText = when {
            C.TRACK_TYPE_TEXT in params.disabledTrackTypes -> null
            else -> params.overrides.values.firstOrNull { it.type == C.TRACK_TYPE_TEXT }?.mediaTrackGroup
                ?: definitions.indices.firstOrNull {
                    mappedTrackInfo.getRendererType(it) == C.TRACK_TYPE_TEXT && definitions[it] != null
                }
                    ?.let { definitions[it]?.group }
        }
        if (group == primaryText) return
        definitions[renderer] = ExoTrackSelection.Definition(group, 0)
    }

    /**
     * 去掉 [tracks] 里第二条字幕的选中标记，剩下的就是第一条字幕。在主线程上调用，[params] 是播放器当前的选轨参数：
     * 第二条和第一条选的是同一组时（这时不会交给第二个渲染器），按覆盖设置认出它是第一条，不去掉。
     */
    fun withoutSecondary(tracks: Tracks, params: TrackSelectionParameters): Tracks {
        val secondary = secondaryGroup ?: return tracks
        if (params.overrides[secondary]?.type == C.TRACK_TYPE_TEXT) return tracks
        if (tracks.groups.none { it.mediaTrackGroup == secondary && it.isSelected }) return tracks
        return Tracks(
            tracks.groups.map { group ->
                if (group.mediaTrackGroup != secondary) return@map group
                Tracks.Group(
                    group.mediaTrackGroup,
                    group.isAdaptiveSupported,
                    IntArray(group.length) { group.getTrackSupport(it) },
                    BooleanArray(group.length),
                )
            },
        )
    }

    companion object {
        /** 第二个字幕渲染器的轨道类型，Media3 留给应用自己用的编号。 */
        const val SECONDARY_TEXT_TRACK_TYPE = C.TRACK_TYPE_CUSTOM_BASE + 1
    }
}
