package io.github.gladtbam.koi.feature.player

import androidx.media3.common.PlaybackException
import io.github.gladtbam.koi.core.data.PlaybackSettingsRepository
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.PlaybackIssueKind
import io.github.gladtbam.koi.core.model.ServerVideo
import io.github.gladtbam.koi.player.engine.DecodeFailure
import io.github.gladtbam.koi.player.engine.DecodingAbility
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * 本机解不了视频时怎么接着播：先请服务器转码，转不了再用 FFmpeg 软解试一次，都不行才报错。软解跟不上时也交给服务器。
 * 服务器转出来的 HEVC 放不了时，请它改用 H.264。
 */
internal class DecodeRescue(
    private val stage: PlayerStage,
    private val scope: CoroutineScope,
    private val applicationScope: CoroutineScope,
    private val settings: PlaybackSettingsRepository,
    private val notices: NoticeBoard,
    private val host: Host,
) {
    interface Host {
        /** 正在播的是服务器给的流时，视频是怎么来的；直接播放时为 null。 */
        val serverVideo: ServerVideo?

        /** 请服务器转码时不再要 HEVC，见 [PlayPlans.avoidHevc]。 */
        var avoidHevc: Boolean

        /** 现在的播放器先用 FFmpeg 软解视频。 */
        val softwareVideo: Boolean

        /** 正在换播放方式。 */
        val switching: Boolean

        /** 账号能不能让服务器转码视频；null 表示还没读到，当作能。 */
        val canTranscodeVideo: Boolean?

        /** 现在播的音轨，音轨放不了时为 null。 */
        fun currentAudio(): Int?

        /** 选的音轨，放不了时也算。 */
        fun chosenAudio(): Int?

        suspend fun softwareDecoding(version: MediaVersion): DecodingAbility

        /** 从现在的位置换一种方式接着播。 */
        fun switchSource(audioIndex: Int?, onFailure: () -> Unit)

        fun showError(errorCode: Int)

        fun report(kind: PlaybackIssueKind, errorCode: Int? = null, extra: Map<String, String> = emptyMap())
    }

    /** 正在查 FFmpeg 能不能软解。 */
    private var checkJob: Job? = null

    /** 软解跟不上、正在换成服务器转码时，原来的播放器又出错了：没换成的话它也播不下去了。 */
    private var errorWhileSwitching: Int? = null

    fun cancel() {
        checkJob?.cancel()
    }

    /** 解码、解析出错。服务器原样复制的视频解不了时，也请它重新编码试一次。 */
    fun onFailure(failure: DecodeFailure, errorCode: Int) {
        val playing = stage.playing ?: return
        val server = host.serverVideo
        when {
            // 已经在换了
            host.switching && (playing.decodeFailure != null || playing.softwareFallback) ->
                errorWhileSwitching = errorCode
            !failure.audio && canDropHevc() -> {
                host.report(PlaybackIssueKind.DECODE_FALLBACK, errorCode, mapOf("server.hevc" to "true"))
                withoutHevc(errorCode)
            }
            playing.decodeFailure == null && !playing.serverRefused &&
                (server == null || (server == ServerVideo.COPIED && failure.video)) ->
                askServer(playing, failure, errorCode)
            server != null -> host.showError(errorCode)
            else -> trySoftware(playing, failure, errorCode)
        }
    }

    /** 网络、读取出错。服务器说能用 HEVC 编码，真去编时却失败了，取流会返回错误：改用 H.264 再请求一次。 */
    fun onReadError(errorCode: Int) {
        val refused = errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS
        if (refused && canDropHevc()) withoutHevc(errorCode) else host.showError(errorCode)
    }

    private fun canDropHevc() = host.serverVideo == ServerVideo.HEVC && !host.avoidHevc

    /** 从出错的位置请服务器改用 H.264。原文件本来能不能直接播放和这个没有关系，不记成 [PlayingItem.decodeFailure]。 */
    private fun withoutHevc(errorCode: Int) {
        host.avoidHevc = true
        host.switchSource(host.chosenAudio()) { host.showError(errorCode) }
    }

    /**
     * FFmpeg 软解视频跟不上：记下这类视频（[key]），以后直接交给服务器。账号能转码视频时从当前位置改由服务器转码，
     * 请求不到或不能转码时接着在本机播，提示一次可能卡顿。
     */
    fun onSoftwareTooSlow(key: String) {
        applicationScope.launch { settings.update { it.copy(slowSoftwareDecoding = it.slowSoftwareDecoding + key) } }
        host.report(PlaybackIssueKind.SOFTWARE_DECODE_TOO_SLOW)
        val playing = stage.playing ?: return
        if (host.canTranscodeVideo == false || playing.decodeFailure != null || playing.serverRefused) {
            noticeSlow(playing)
            return
        }
        playing.decodeFailure = DecodeFailure(video = true, audio = false, tooSlow = true)
        errorWhileSwitching = null
        notices.whenStarted = PlayerNotice.SLOW_DECODING_TRANSCODED
        host.switchSource(host.chosenAudio()) {
            playing.decodeFailure = null
            notices.whenStarted = null
            // 原来的播放器一般还在播，不报错
            errorWhileSwitching?.let(host::showError) ?: noticeSlow(playing)
        }
    }

    private fun noticeSlow(playing: PlayingItem) {
        if (playing.slowDecodingNoticed) return
        playing.slowDecodingNoticed = true
        notices.show(PlayerNotice.SLOW_DECODING, NoticeBoard.LONG_NOTICE_MS)
    }

    /** 从出错的位置换成转码接着播。转码也请求不到时试 FFmpeg 软解。 */
    private fun askServer(playing: PlayingItem, failure: DecodeFailure, errorCode: Int) {
        host.report(
            PlaybackIssueKind.DECODE_FALLBACK,
            errorCode,
            mapOf("failure.video" to failure.video.toString(), "failure.audio" to failure.audio.toString()),
        )
        playing.decodeFailure = failure
        host.switchSource(host.chosenAudio()) { trySoftware(playing, failure, errorCode) }
    }

    /** 服务器帮不上忙：视频是设备的解码器出错、FFmpeg 能解的，从出错的位置改用软解，否则报错。 */
    private fun trySoftware(playing: PlayingItem, failure: DecodeFailure, errorCode: Int) {
        if (!failure.video || host.softwareVideo || playing.softwareFallback) {
            host.showError(errorCode)
            return
        }
        playing.softwareFallback = true
        checkJob = scope.launch {
            val ability = host.softwareDecoding(playing.version)
            if (stage.playing !== playing) return@launch
            if (ability == DecodingAbility.UNSUPPORTED) {
                host.showError(errorCode)
                return@launch
            }
            playing.decodeFailure = null
            playing.ignoresQuality = true
            host.switchSource(host.currentAudio()) { host.showError(errorCode) }
        }
    }
}
