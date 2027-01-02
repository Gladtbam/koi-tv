package io.github.gladtbam.koi.feature.player

import androidx.media3.common.PlaybackException
import io.github.gladtbam.koi.core.model.PlaybackIssue
import io.github.gladtbam.koi.core.model.PlaybackIssueKind
import io.github.gladtbam.koi.core.model.PlaybackService
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.Telemetry
import io.github.gladtbam.koi.core.model.TelemetryConsent
import io.github.gladtbam.koi.core.model.errorOrNull
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** 播放出了问题：停下来显示原因，看是不是登录失效，报告给开发者，把诊断报告传到服务器。只在主线程上用。 */
internal class PlaybackProblems(
    private val stage: PlayerStage,
    private val scope: CoroutineScope,
    private val server: PlaybackService,
    private val telemetry: Telemetry,
    /** 出错了，播放器还在播的话停下：解不了视频时声音可能还在播。 */
    private val stopPlayer: () -> Unit,
    private val expireSession: suspend (Session) -> Unit,
) {
    /** 上一次出错的错误代码，重试时又没换成转码就还是显示它。 */
    var lastErrorCode = PlaybackException.ERROR_CODE_UNSPECIFIED
        private set

    /** 上一次只是断了网，或者读取出错：直接播放本来能放，照原样接着播就行。 */
    val wasInterrupted: Boolean get() = isInterruption(playbackErrorKind(lastErrorCode))

    fun show(errorCode: Int) {
        lastErrorCode = errorCode
        stopPlayer()
        val kind = playbackErrorKind(errorCode)
        // 网络和读取出错多半是网络或服务器的问题，不报告
        if (!isInterruption(kind)) report(PlaybackIssueKind.PLAYBACK_ERROR, errorCode)
        stage.update {
            it.copy(
                isBuffering = false,
                error = PlayerError.Playback(
                    kind = kind,
                    codeName = PlaybackException.getErrorCodeName(errorCode),
                    transcodeError = stage.playing?.transcodeError,
                ),
            )
        }
    }

    /**
     * 视频地址返回 401：令牌可能失效了，也可能只是这个地址不让看，或者服务器前面的代理不放行。
     * 再问一次服务器，确实失效才退出账号，否则当作普通的播放错误。
     */
    fun onUnauthorized(errorCode: Int) {
        val session = stage.playing?.session
        val playback = stage.playback.value
        scope.launch {
            val account = session?.let { server.account(it) }
            when {
                session != null &&
                    account?.errorOrNull == ServerError.SESSION_EXPIRED -> expireSession(session)
                // 问的这会儿已经换了集或者重试了，出错的那个播放器不在了
                stage.playback.value === playback -> show(errorCode)
            }
        }
    }

    /** 用户开了错误报告时报告一次播放问题，带上格式和解码情况。要在放掉播放器之前调用。 */
    fun report(kind: PlaybackIssueKind, errorCode: Int? = null, extra: Map<String, String> = emptyMap()) {
        if (telemetry.consent.value != TelemetryConsent.ENABLED) return
        val snapshot = stage.playback.value?.diagnostics?.snapshot()
        telemetry.reportPlaybackIssue(
            PlaybackIssue(
                kind = kind,
                method = stage.source.issueMethod(),
                errorCode = errorCode?.let(PlaybackException::getErrorCodeName),
                details = playbackIssueDetails(snapshot, stage.playing?.version) + extra,
            ),
        )
    }

    /** 把诊断报告（纯文本）传到服务器的日志里。正在上传时再按不重复上传。 */
    fun uploadDiagnostics(report: String) {
        val session = stage.playing?.session ?: return
        val ready = stage.ready ?: return
        if (ready.diagnosticsUpload == DiagnosticsUpload.Uploading) return
        stage.update { it.copy(diagnosticsUpload = DiagnosticsUpload.Uploading) }
        scope.launch {
            val upload = when (val result = server.uploadDiagnostics(session, report)) {
                is ServerResult.Success -> DiagnosticsUpload.Done(result.value)
                is ServerResult.Failure -> DiagnosticsUpload.Failed(result.error)
            }
            stage.update { it.copy(diagnosticsUpload = upload) }
        }
    }

    private fun isInterruption(kind: PlaybackErrorKind) =
        kind == PlaybackErrorKind.NETWORK || kind == PlaybackErrorKind.READ
}
