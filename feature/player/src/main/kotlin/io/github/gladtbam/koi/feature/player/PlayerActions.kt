package io.github.gladtbam.koi.feature.player

import androidx.compose.ui.graphics.ImageBitmap
import io.github.gladtbam.koi.core.data.subtitles.LocalSubtitle
import io.github.gladtbam.koi.core.model.DialogueBoost
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaSegment
import io.github.gladtbam.koi.core.model.PictureSize
import io.github.gladtbam.koi.core.model.RemoteSubtitle
import io.github.gladtbam.koi.core.model.StreamQuality
import io.github.gladtbam.koi.core.model.SubtitleLook
import io.github.gladtbam.koi.core.model.VideoDecoding

/** 播放页上能做的操作，由 [PlayerViewModel] 执行。 */
interface PlayerActions {
    // 跟着一起看的组时，播放、暂停、跳转由组让大家一起执行，所以都经过这里，不直接操作播放器

    fun play()

    fun pause()

    fun togglePlay()

    fun seekTo(positionMillis: Long)

    /** 跳到上一句或下一句（[next]）字幕。 */
    fun seekToSubtitleLine(next: Boolean)

    /** 开始逐帧看：先暂停。一起看时不能，返回 false。 */
    fun openFrameStep(): Boolean

    /** 前进或后退一帧。上一步还没走完时不理会。 */
    fun stepFrame(forward: Boolean, held: Boolean)

    /** 不逐帧看了，播放器跟到画面上这一帧。没在逐帧看时什么都不做。 */
    fun closeFrameStep()

    /** 截 [source] 现在的画面，存成图片。 */
    fun takeScreenshot(source: FrameSource)

    /** 打开给手机看截图的局域网网页。 */
    fun openScreenshotPage()

    fun closeScreenshotPage()

    /** 开童锁，见 [ChildLock]。暂停着的接着播。 */
    fun lockForChild()

    fun playNextEpisode()

    fun playPreviousEpisode()

    /** 播“本季剧集”里选的一集。 */
    fun playSeasonEpisode(episode: MediaItem)

    /** 出错后重试。 */
    fun retry()

    fun skip(segment: MediaSegment)

    /** 按设置自动跳过 [segment]；现在不能跳时返回 false，改成提示。 */
    fun autoSkip(segment: MediaSegment): Boolean

    fun undoAutoSkip()

    fun selectAudio(index: Int)

    /** [index] 为 null 时关闭字幕。 */
    fun selectSubtitle(index: Int?)

    fun selectSecondarySubtitle(index: Int?)

    fun updateSubtitleDelay(transform: (Long) -> Long)

    fun updateSubtitleLook(transform: (SubtitleLook) -> SubtitleLook)

    /** 让服务器在字幕网站上搜索，[language] 是三个字母的代码。 */
    fun searchRemoteSubtitles(language: String)

    fun downloadRemoteSubtitle(subtitle: RemoteSubtitle)

    /** 打开收字幕的局域网网页。 */
    fun openSubtitlePage()

    fun closeSubtitlePage()

    fun deleteLocalSubtitle(subtitle: LocalSubtitle)

    fun updateAudioDelay(transform: (Long) -> Long)

    fun setNightMode(enabled: Boolean)

    fun setDialogueBoost(level: DialogueBoost)

    /** 音量调高或调低几档。 */
    fun stepVolumeBoost(steps: Int)

    fun setVolumeBoost(db: Int)

    fun selectQuality(quality: StreamQuality)

    fun setPlaybackSpeed(speed: Float)

    fun setPictureSize(size: PictureSize)

    fun selectVideoDecoding(decoding: VideoDecoding)

    fun setSleepTimer(option: SleepTimerOption)

    /** 睡眠定时快到时按了键：还有人在看，取消定时。 */
    fun dismissSleepPrompt()

    /** 把诊断报告（纯文本）传到服务器的日志里。 */
    fun uploadDiagnostics(report: String)

    /** 第一次播放时先暂停、显示按键说明，返回 true。 */
    fun openKeyHelp(): Boolean

    /** 看过按键说明了，接着播放。 */
    fun closeKeyHelp()

    /** 第 [thumbnailIndex] 张拖动预览缩略图；没有或者取不到时为 null。 */
    suspend fun thumbnail(thumbnailIndex: Int): ImageBitmap?
}
