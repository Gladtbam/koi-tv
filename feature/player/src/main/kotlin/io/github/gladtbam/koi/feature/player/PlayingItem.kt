package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.data.TrackOrder
import io.github.gladtbam.koi.core.data.subtitles.ItemSubtitles
import io.github.gladtbam.koi.core.data.subtitles.withLocalSubtitles
import io.github.gladtbam.koi.core.data.trackPreferenceGroup
import io.github.gladtbam.koi.core.model.Loudness
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.PictureSize
import io.github.gladtbam.koi.core.model.PlayMethod
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.StereoSide
import io.github.gladtbam.koi.core.model.StreamQuality
import io.github.gladtbam.koi.core.model.SubtitleTiming
import io.github.gladtbam.koi.core.model.VideoDecoding
import io.github.gladtbam.koi.player.engine.DecodeFailure
import io.github.gladtbam.koi.player.engine.PlaybackTuning
import io.github.gladtbam.koi.player.engine.VideoLoading
import kotlinx.coroutines.Job

/**
 * 正在播的条目，和只属于它的状态：用哪个版本、加了哪些字幕、试过哪些播放方式。
 * 换一集时整个换掉，上一集的就不会带过来；这次观看内一直有效的（播放速度、睡眠定时、选的画质）不在这里。
 */
internal class PlayingItem(
    val session: Session,
    val item: MediaItem,
    /** 正在播的版本，里面已经加上了 [localSubtitles]。 */
    var version: MediaVersion,
    /** 从手机传来的、这一集能用的字幕。 */
    localSubtitles: ItemSubtitles = ItemSubtitles.EMPTY,
    /** 音轨和字幕的列表怎么排。 */
    val trackOrder: TrackOrder = TrackOrder.AS_IN_FILE,
    /** 没有为这一集单独选过时会用的字幕：删掉正在用的那条传来的字幕后换成它。 */
    val automaticSubtitle: Int? = null,
    /** 画面比例，按剧记住。 */
    var pictureSize: PictureSize = PictureSize.ORIGINAL,
    /** 视频由谁解码，按剧记住。 */
    var videoDecoding: VideoDecoding = VideoDecoding.AUTO,
    /** 立体声听左右哪一边，按剧记住。 */
    var stereoSide: StereoSide = StereoSide.BOTH,
    /** 音量增强的分贝数，按剧记住。 */
    var volumeBoostDb: Int = 0,
    /** 量到的响度，按剧记住，换播放器时接着用，见 [loudnessFor]。没量过为 null。 */
    var loudness: Loudness? = null,
    /** 各条字幕错开多少：延迟按文件记住，快慢按剧记住，单独对齐过的按文件和字幕记住。 */
    val subtitleTimings: SubtitleTimings = SubtitleTimings(),
) {
    val id: String get() = item.id

    /** 记音轨、字幕等偏好用的分组，见 [trackPreferenceGroup]。 */
    val group: String = item.trackPreferenceGroup

    var localSubtitles: ItemSubtitles = localSubtitles
        private set

    /** 上一个播放器放的是哪条音轨、怎么播的。 */
    private var played: Pair<Int?, PlayMethod>? = null

    /** 新的播放器放音轨 [audio]、按 [method] 播放，声音大概有多响。和上一个播放器放的不一样时，量到的只作参考。 */
    fun loudnessFor(audio: Int?, method: PlayMethod): Loudness? {
        val now = audio to method
        if (played != null && played != now) loudness = loudness?.unsure()
        played = now
        return loudness
    }

    /** 正在显示的字幕错开多少。换播放器（转码、换音轨）时照样设上。 */
    val subtitleTiming: SubtitleTiming get() = subtitleTimings.current

    /** 自己听片头片尾时记下的，见 [OpeningFinder]；服务器有数据、不用听时为 null。换播放器时接着用。 */
    var heard: HeardEpisode? = null

    /** 用户自己调过字幕的时间，不再提示对齐。 */
    var subtitleTimedByHand = false

    /** 还能提示几次外挂字幕对不上，见 [SubtitleOffers]。 */
    var subtitleOffersLeft = SubtitleOffers.MAX_OFFERS

    /** 校正越播越偏的字幕时，已经对准的第一处。 */
    var alignedSubtitles: SubtitleTiming.Aligned? = null

    /** 停下来一会儿后把调好的字幕时间存下；单独对齐过的字幕（键见 [SubtitleTimings.alignedKey]）各存各的。 */
    val subtitleSaveJobs = mutableMapOf<String?, Job>()

    /** 直接播放时解码出错，换成转码；这一集之后都转码，出错的那一路不再原样转发。 */
    var decodeFailure: DecodeFailure? = null

    /** 硬解出过错，服务器又帮不上忙：这一集改用 FFmpeg 软解。 */
    var softwareFallback = false

    /** 见 [originalOnly]。用户再选画质时照选的来。 */
    var ignoresQuality = false

    /** 服务器帮不上忙、改用软解了：只能放原文件，选的画质、按网速降的画质都要服务器转，不管它们。 */
    val originalOnly: Boolean get() = ignoresQuality && softwareFallback && decodeFailure == null

    /** 跟不上时能不能用几个连接读视频；服务器拒绝过以后，这一集里不再试。 */
    var parallelLoading = session.server.parallelLoading

    /** 按播放方式 [method] 和设置怎么读视频。 */
    fun loading(method: PlayMethod, tuning: PlaybackTuning): VideoLoading = if (method == PlayMethod.DIRECT_PLAY) {
        VideoLoading(parallelLoading, tuning.bufferToStorage, tuning.bufferVolumeId, version.bitrate)
    } else {
        VideoLoading()
    }

    /** 已经提示过本机解码吃力。 */
    var slowDecodingNoticed = false

    /** 上一次请服务器转码失败的原因，直接播放出错时一起提示。 */
    var transcodeError: ServerError? = null
        private set

    /**
     * 服务器明确不给转这个片子，不再请求。网络断了、超时这类一时的问题不算，下次照样请求；
     * Koi 按账号权限自己判断的也不算：视频不能重新编码，只要原样复制的还可以请求。
     */
    var serverRefused = false
        private set

    fun transcodeFailed(failure: SourceChoice.Failed) {
        transcodeError = failure.error
        serverRefused = failure.fromServer && !failure.error.isTemporary
    }

    /** 请求到了，或者要重新请求一次。 */
    fun forgetTranscodeError() {
        transcodeError = null
        serverRefused = false
    }

    /** 网速不够播放原文件时按网速选的画质，代替原画；网速够或者没量时为 null。 */
    var autoQuality: StreamQuality? = null

    /** 换画质还没换好之前的画质：没换成，或者没换好又去换别的时，退回到它。 */
    var qualityBeforeSwitch: QualityChoice? = null

    /** 选了新的解码方式、还没换好时，真正在用的那种；没换成时用 [restoreDecoding] 退回去。 */
    private var decodingBeforeSwitch: DecodingState? = null

    private class DecodingState(val decoding: VideoDecoding, val failure: DecodeFailure?, val softwareFallback: Boolean)

    /** 改用 [decoding]，重新试一次：之前解码出错、软解跟不上的不算了。连着换几次时，要退回的还是最开始那种。 */
    fun changeDecoding(decoding: VideoDecoding) {
        if (decodingBeforeSwitch == null) {
            decodingBeforeSwitch = DecodingState(
                videoDecoding,
                decodeFailure,
                softwareFallback,
            )
        }
        videoDecoding = decoding
        decodeFailure = null
        softwareFallback = false
    }

    fun decodingChanged() {
        decodingBeforeSwitch = null
    }

    fun restoreDecoding() {
        val before = decodingBeforeSwitch ?: return
        decodingBeforeSwitch = null
        videoDecoding = before.decoding
        decodeFailure = before.failure
        softwareFallback = before.softwareFallback
    }

    /** 传来的字幕多了或少了，[version] 里的跟着变。 */
    fun useLocalSubtitles(subtitles: ItemSubtitles) {
        localSubtitles = subtitles
        version = version.withLocalSubtitles(subtitles.files)
    }
}

/** 用户选的画质 [quality] 和按网速选的画质 [auto]；[ignored] 是这一集暂时不管它们，见 [PlayingItem.originalOnly]。 */
internal class QualityChoice(val quality: StreamQuality?, val auto: StreamQuality?, val ignored: Boolean = false) {
    val current: StreamQuality get() = if (ignored) StreamQuality.AUTO else auto ?: quality ?: StreamQuality.AUTO
}
