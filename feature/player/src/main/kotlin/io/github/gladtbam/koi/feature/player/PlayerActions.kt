package io.github.gladtbam.koi.feature.player

import androidx.compose.ui.graphics.ImageBitmap
import io.github.gladtbam.koi.core.data.subtitles.LocalSubtitle
import io.github.gladtbam.koi.core.model.DialogueBoost
import io.github.gladtbam.koi.core.model.LoadingDisplay
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaSegment
import io.github.gladtbam.koi.core.model.PictureBrightness
import io.github.gladtbam.koi.core.model.PictureSize
import io.github.gladtbam.koi.core.model.RemoteSubtitle
import io.github.gladtbam.koi.core.model.StereoSide
import io.github.gladtbam.koi.core.model.StreamQuality
import io.github.gladtbam.koi.core.model.SubtitleLook
import io.github.gladtbam.koi.core.model.VideoDecoding
import io.github.gladtbam.koi.player.engine.SoundOutputChoice

/** 面板里只改一个值、马上生效的几项，不用管现在在播什么，由 [LiveSettings] 执行。 */
interface LiveAdjustments {
    /** 声音从哪个设备出来。 */
    val soundOutputs: SoundOutputChoice

    fun updateSubtitleLook(transform: (SubtitleLook) -> SubtitleLook)

    fun setDialogueBoost(level: DialogueBoost)

    /** 立体声音轨听左右哪一边。 */
    fun setStereoSide(side: StereoSide)

    /** 音量调高或调低几档。 */
    fun stepVolumeBoost(steps: Int)

    fun setVolumeBoost(db: Int)

    /** 统一各片音量。 */
    fun setVolumeLeveling(enabled: Boolean)

    fun updateAudioDelay(transform: (Long) -> Long)

    fun setPictureSize(size: PictureSize)

    /** 画面调暗到 [percent]，见 [PictureBrightness]。 */
    fun setPictureBrightness(percent: Int)

    fun setLoadingDisplay(display: LoadingDisplay)
}

/** 右下角提示外挂字幕对不上时能做的，见 [SubtitleOffer]。 */
interface SubtitleOfferActions {
    /** 照着提示的调。 */
    fun accept()

    /** 不用调：这一集不再提。 */
    fun dismiss()

    /** 显示了一会儿没人理，先收起。 */
    fun expire()
}

/** 字幕面板、在线搜索和从手机添加字幕的面板里能做的，由 [SubtitleControls] 执行。选主字幕见 [PlaybackActions.selectSubtitle]。 */
interface SubtitleActions {
    fun selectSecondary(index: Int?)

    fun updateDelay(transform: (Long) -> Long)

    /** 按现在的位置对准，见 [SubtitleSync.alignByHand]。 */
    fun align()

    /**
     * 跳到上一句或下一句（[next]）字幕。上一句没读到时（刚从中间开始播）后退几秒，一样能重听；
     * 没有下一句时提示。
     */
    fun seekToLine(next: Boolean)

    /** 让服务器在字幕网站上搜索这一集的，[language] 是三个字母的代码。正在下载时不打断。 */
    fun search(language: String)

    /** 让服务器下载 [subtitle] 存成外挂字幕，等它出现在条目里，再从当前位置换上它，并按剧记下。 */
    fun download(subtitle: RemoteSubtitle)

    /** 打开收字幕的局域网网页，只在“从手机添加字幕”面板显示时开着。 */
    fun openPage()

    fun closePage()

    fun delete(subtitle: LocalSubtitle)
}

/** 逐帧看，由 [FrameSteps] 执行。 */
interface FrameStepActions {
    /** 开始逐帧看：先暂停。一起看时不能，返回 false。 */
    fun open(): Boolean

    /** 前进或后退一帧，[held] 表示是按住不放时系统重复发来的。上一步还没走完时，按住的不理会。 */
    fun step(forward: Boolean, held: Boolean)

    /** 不逐帧看了，播放器跟到画面上这一帧。没在逐帧看时什么都不做。 */
    fun close()
}

/** 收藏正在放的，由 [PlayerFavorites] 执行。 */
interface FavoriteActions {
    /** 打开“更多”面板时：读整部剧收藏了没有。 */
    fun load()

    /** [wholeSeries] 为 true 时是整部剧，不然是正在放的这一集（这部电影）。 */
    fun set(favorite: Boolean, wholeSeries: Boolean)

    /** 遥控器按键：收藏了就取消，没有就收藏，并在画面上提示；单集算整部剧。 */
    fun toggle()
}

/** 截图，由 [PlayerScreenshots] 执行。 */
interface ScreenshotActions {
    /**
     * 截 [source] 现在的画面，存成图片。上一张还没存好时再按不算。
     * [subtitles] 为 false 时不带字幕；为 true 时看设置（[setWithSubtitles]）。
     */
    fun take(source: FrameSource, subtitles: Boolean = true)

    /** 以后截图带不带字幕。 */
    fun setWithSubtitles(subtitles: Boolean)

    /** 打开给手机看截图的局域网网页，只在“在手机上查看截图”面板显示时开着。 */
    fun openPage()

    fun closePage()
}

/** 睡眠定时，由 [SleepCountdown] 执行。 */
interface SleepActions {
    fun set(option: SleepTimerOption)

    /** 睡眠定时快到时按了键：还有人在看，取消定时。没在提示时什么都不做。 */
    fun dismissPrompt()
}

/** 换画质、换解码方式，由 [SourceSwitcher] 执行。 */
interface SourceActions {
    fun selectQuality(quality: StreamQuality)

    fun selectDecoding(decoding: VideoDecoding)
}

/** 播放页上能做的操作，由 [PlayerViewModel] 执行；成组的几项各由一个类执行，加新的操作先看放进哪一组。 */
interface PlayerActions : PlaybackActions {
    /** 面板里改了马上生效的几项。 */
    val adjust: LiveAdjustments

    val subtitleOffers: SubtitleOfferActions

    val handover: HandoverActions

    val speed: SpeedActions

    /** 跳过片头、片尾。 */
    val skipping: SkipActions

    val jumps: JumpActions

    val subtitles: SubtitleActions

    val sources: SourceActions

    val frames: FrameStepActions

    val favorites: FavoriteActions

    val screenshots: ScreenshotActions

    val sleep: SleepActions

    val keyHelp: KeyHelpActions

    /** 开童锁，见 [ChildLock]。暂停着的接着播。 */
    fun lockForChild()

    fun playNextEpisode()

    fun playPreviousEpisode()

    /** 播“本季剧集”里选的一集。 */
    fun playSeasonEpisode(episode: MediaItem)

    /** 把诊断报告（纯文本）传到服务器的日志里。 */
    fun uploadDiagnostics(report: String)

    /** 第 [thumbnailIndex] 张拖动预览缩略图；没有或者取不到时为 null。 */
    suspend fun thumbnail(thumbnailIndex: Int): ImageBitmap?
}

/** 跳过片头、片尾这些片段。 */
interface SkipActions {
    /** 按提示跳过 [segment]。 */
    fun skip(segment: MediaSegment)

    /** 按设置自动跳过 [segment]；现在不能跳时返回 false，改成提示。 */
    fun autoSkip(segment: MediaSegment): Boolean

    /** 撤销刚才的自动跳过，回到跳过前的位置；已经换到下一集时换回来。 */
    fun undo()
}
