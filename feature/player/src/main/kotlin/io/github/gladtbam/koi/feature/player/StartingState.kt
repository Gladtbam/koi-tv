package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.model.ItemDetail
import io.github.gladtbam.koi.core.model.PlaybackRequest

/** 刚开始播放 [detail] 时的界面状态，来自条目、设置和按剧记住的；和播放器、画质有关的由播放页接着填。 */
internal fun StartingItem.startingState(detail: ItemDetail, request: PlaybackRequest) = PlayerUiState.Ready(
    item = detail.item,
    recorded = request.recorded,
    overview = detail.overview?.trim()?.ifEmpty { null },
    version = playing.version,
    chapters = detail.chapters,
    localSubtitles = playing.localSubtitles.files,
    // 先按章节名推断，服务器的片段到了再换
    skipSegments = SkipSegments.resolve(emptyList(), detail.chapters, detail.item.runTimeMillis),
    skipPreferences = settings.skipPreferences,
    pauseInfo = settings.pauseInfo,
    playingClock = settings.playingClock,
    subtitlesInBlackBar = settings.subtitlesInBlackBar,
    pictureBrightnessPercent = settings.pictureBrightnessPercent,
    textSubtitleStyle = settings.textSubtitleStyle,
    subtitleTiming = playing.subtitleTiming,
    pictureSize = playing.pictureSize,
    videoDecoding = playing.videoDecoding,
    stereoSide = playing.stereoSide,
    volumeBoostDb = playing.volumeBoostDb,
    transcodeAllowed = !playing.serverRefused,
    autoQuality = playing.autoQuality != null,
    remoteSubtitlesAllowed = playing.session.permissions?.remoteSubtitles == true,
)
