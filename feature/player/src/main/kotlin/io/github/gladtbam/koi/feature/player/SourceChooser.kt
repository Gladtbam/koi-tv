package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.model.HdrVideoMode
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.PlaybackPermissions
import io.github.gladtbam.koi.core.model.PlaybackService
import io.github.gladtbam.koi.core.model.PlaybackSource
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.StreamQuality
import io.github.gladtbam.koi.core.model.VideoDecoding
import io.github.gladtbam.koi.core.model.allowsServerStream
import io.github.gladtbam.koi.player.engine.DecodeFailure
import io.github.gladtbam.koi.player.engine.DecodeOptions
import io.github.gladtbam.koi.player.engine.DecodingAbility
import io.github.gladtbam.koi.player.engine.DirectPlayCheck
import io.github.gladtbam.koi.player.engine.HdrOutput
import io.github.gladtbam.koi.player.engine.PlaybackDevice
import io.github.gladtbam.koi.player.engine.TranscodeReason
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 打算怎么播一个版本，[SourceChooser] 判断时要看的都在这里。 */
internal data class PlayPlan(
    val version: MediaVersion,
    /** 要听的音轨。 */
    val audioIndex: Int?,
    val quality: StreamQuality,
    /** 要请服务器转时改用的画质，见 [AutoQuality.chooseForStream]；null 表示还是用 [quality]。能直接播放时不看它。 */
    val streamQuality: StreamQuality? = null,
    /** [quality] 是按网速降下来的，不是用户选的。 */
    val loweredForBandwidth: Boolean = false,
    /** 用户选的解码方式，这个视频用不了时按自动。 */
    val decoding: VideoDecoding = VideoDecoding.AUTO,
    val hdrMode: HdrVideoMode = HdrVideoMode.AUTO,
    /** 账号的权限；还没读到时为 null，当作都允许。 */
    val permissions: PlaybackPermissions?,
    /** 服务器已经明确不给转这一集。 */
    val serverRefused: Boolean = false,
    /** 直接播放已经出过错，一定要请服务器。 */
    val failure: DecodeFailure? = null,
    /** 服务器转出来的 HEVC 出过错，只要 H.264。 */
    val avoidHevc: Boolean = false,
)

/** 选好的播放方式。 */
internal sealed interface SourceChoice {
    /** [reason] 为 null 时是直接播放。 */
    data class Ready(
        val source: PlaybackSource,
        val reason: TranscodeReason?,
        /** 让本机的解码器把 HDR 转成 SDR。 */
        val convertHdr: Boolean = false,
        /** 不用设备的视频解码器，用 FFmpeg 软解。 */
        val softwareVideo: Boolean = false,
    ) : SourceChoice

    /** [fromServer] 为 false 时是 Koi 按账号权限自己判断的，没有问服务器。 */
    data class Failed(val error: ServerError, val fromServer: Boolean = true) : SourceChoice
}

/** 决定一个版本怎么播：能直接播放就直接播放，不能就请服务器转码。查询设备解码器要几十毫秒，放到 [background]。 */
internal class SourceChooser(
    private val device: PlaybackDevice,
    private val server: PlaybackService,
    private val background: CoroutineContext = Dispatchers.Default,
) {
    /** 问设备的结果。[reason] 为 null 时能直接播放。 */
    private class Check(val reason: TranscodeReason?, val options: DecodeOptions, hdrOutput: HdrOutput) {
        val convertHdr = hdrOutput == HdrOutput.SDR_ON_DEVICE
        val softwareVideo = options.decoding == VideoDecoding.SOFTWARE
    }

    suspend fun choose(session: Session, itemId: String, plan: PlayPlan): SourceChoice {
        val version = plan.version
        val failedVideo = plan.failure?.video == true
        val check = withContext(background) { check(plan) }
        if (check.reason == null) return direct(session, itemId, version, check)
        val quality = plan.streamQuality ?: plan.quality
        val reencodeVideo = withContext(background) {
            device.reencodesVideo(version, failedVideo, quality, check.options)
        }
        // 账号的权限不够时不去请求：比如只能转封装的账号要重新编码视频，服务器会给地址，取流时才失败
        if (!plan.permissions.allowsServerStream(reencodeVideo)) {
            return SourceChoice.Failed(ServerError.TRANSCODE_NOT_ALLOWED, fromServer = false)
        }
        val request = withContext(background) {
            device.transcodeRequest(
                version,
                plan.audioIndex,
                failedVideo = failedVideo,
                failedAudio = plan.failure?.audio == true,
                quality = quality,
                options = check.options,
                avoidHevc = plan.avoidHevc,
            )
        }
        return when (val result = server.transcodeSource(session, itemId, version, request)) {
            // 服务器原样复制视频（只换容器或音频）时，HDR 还是由本机转，选了软解的也照样软解
            is ServerResult.Success -> SourceChoice.Ready(
                result.value.copy(serverVideo = request.serverVideo(version.video)),
                check.reason,
                convertHdr = check.convertHdr && !reencodeVideo,
                softwareVideo = check.softwareVideo && !reencodeVideo,
            )
            is ServerResult.Failure -> SourceChoice.Failed(result.error)
        }
    }

    /**
     * 刚开始播放 [playing]、音轨用 [audioIndex] 时怎么播。服务器不肯转码时还是试试直接播放，设备的解码器可能比判断的强；
     * 真解不了时出错再提示。登录失效时返回 null。
     */
    suspend fun start(playing: PlayingItem, audioIndex: Int?, plans: PlayPlans): SourceChoice.Ready? {
        val plan = plans.of(playing, audioIndex)
        val failed = when (val result = choose(playing.session, playing.id, plan)) {
            is SourceChoice.Ready -> return result
            is SourceChoice.Failed -> result
        }
        if (failed.error == ServerError.SESSION_EXPIRED) return null
        if (failed.error == ServerError.TRANSCODE_NOT_ALLOWED && failed.fromServer) {
            plans.transcodeDenied(playing.session)
        }
        playing.transcodeFailed(failed)
        playing.autoQuality = null
        return directAnyway(playing.session, playing.id, plan)
    }

    /** 按 [plan] 会不会直接播放原文件，和 [choose] 是同一套规则，不请求服务器。 */
    suspend fun playsDirectly(plan: PlayPlan): Boolean = withContext(background) { check(plan).reason == null }

    /**
     * 服务器帮不上忙时还是直接播放：设备的解码器可能比判断的强，真解不了时播放器会出错。
     * 本来想让服务器把 HDR 转成 SDR 时，能转的话改由本机转。
     */
    suspend fun directAnyway(session: Session, itemId: String, plan: PlayPlan): SourceChoice.Ready = direct(
        session,
        itemId,
        plan.version,
        withContext(background) { check(plan.copy(serverRefused = true, failure = null)) },
    )

    suspend fun softwareDecoding(version: MediaVersion): DecodingAbility =
        withContext(background) { device.softwareDecoding(version) }

    private fun direct(session: Session, itemId: String, version: MediaVersion, check: Check) = SourceChoice.Ready(
        server.directPlaySource(session, itemId, version),
        reason = null,
        convertHdr = check.convertHdr,
        softwareVideo = check.softwareVideo,
    )

    private fun check(plan: PlayPlan): Check {
        // 本机软解跟不上的视频记了下来；服务器转不了（账号没有权限，或者这一集已经试过不行）时，跟不上也只能在本机播。
        // HDR 转 SDR 也一样
        val serverDecodes = !plan.serverRefused && plan.permissions.allowsServerStream(reencodeVideo = true)
        val hdrOutput = device.hdrOutput(plan.version, plan.hdrMode, serverAllowed = serverDecodes)
        val options = DecodeOptions(
            avoidSlowSoftware = serverDecodes,
            hdrToSdr = hdrOutput == HdrOutput.SDR_ON_SERVER,
            decoding = device.videoDecoding(plan.version, plan.decoding, serverAllowed = serverDecodes),
        )
        val failure = plan.failure
        val reason = when {
            failure == null -> device.directPlayReason(plan.version, plan.audioIndex, plan.quality, options)
                .let {
                    if (it == TranscodeReason.QUALITY && plan.loweredForBandwidth) TranscodeReason.BANDWIDTH else it
                }
            failure.tooSlow -> TranscodeReason.SLOW_DECODING
            else -> TranscodeReason.PLAYBACK_FAILED
        }
        return Check(reason, options, hdrOutput)
    }
}
