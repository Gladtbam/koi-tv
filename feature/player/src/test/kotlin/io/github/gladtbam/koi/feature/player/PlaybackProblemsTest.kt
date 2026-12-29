package io.github.gladtbam.koi.feature.player

import androidx.media3.common.PlaybackException
import io.github.gladtbam.koi.core.model.AccountInfo
import io.github.gladtbam.koi.core.model.PlaybackIssue
import io.github.gladtbam.koi.core.model.PlaybackIssueKind
import io.github.gladtbam.koi.core.model.PlaybackService
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.Telemetry
import io.github.gladtbam.koi.core.model.TelemetryConsent
import io.github.gladtbam.koi.core.testing.testSession
import io.github.gladtbam.koi.core.testing.unused
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlaybackProblemsTest {
    private val stage = stage().apply { source = originalSource }
    private val issues = mutableListOf<PlaybackIssue>()
    private val telemetry = object : Telemetry by unused() {
        override val consent = MutableStateFlow(TelemetryConsent.ENABLED)

        override fun reportPlaybackIssue(issue: PlaybackIssue) {
            issues += issue
        }
    }
    private val server = object : PlaybackService by unused() {
        var account: ServerResult<AccountInfo> = ServerResult.Failure(ServerError.SESSION_EXPIRED)
        var uploads = 0

        override suspend fun account(session: Session) = account

        override suspend fun uploadDiagnostics(session: Session, report: String): ServerResult<String> {
            uploads++
            return ServerResult.Success("koi.log")
        }
    }
    private var stops = 0
    private val expired = mutableListOf<Session>()

    private fun TestScope.problems() =
        PlaybackProblems(stage, this, server, telemetry, stopPlayer = { stops++ }, expireSession = { expired += it })

    private val error get() = stage.ready?.error as? PlayerError.Playback

    @Test
    fun `出错时停下来显示原因，也报告`() = runTest {
        val problems = problems()
        problems.show(PlaybackException.ERROR_CODE_DECODING_FAILED)
        assertEquals(PlaybackErrorKind.DECODER, error?.kind)
        assertEquals(1, stops)
        assertFalse(problems.wasInterrupted)
        val issue = issues.single()
        assertEquals(PlaybackIssueKind.PLAYBACK_ERROR to "direct", issue.kind to issue.method)
        assertEquals("ERROR_CODE_DECODING_FAILED", issue.errorCode)
    }

    @Test
    fun `断网和读取出错不报告，重试时照原样接着播`() = runTest {
        val problems = problems()
        for (code in listOf(
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
        )) {
            problems.show(code)
            assertTrue(problems.wasInterrupted)
            assertEquals(code, problems.lastErrorCode)
        }
        assertEquals(emptyList<PlaybackIssue>(), issues)
    }

    @Test
    fun `没开错误报告时不报告`() = runTest {
        telemetry.consent.value = TelemetryConsent.UNASKED
        problems().show(PlaybackException.ERROR_CODE_DECODING_FAILED)
        assertEquals(emptyList<PlaybackIssue>(), issues)
    }

    @Test
    fun `视频地址不让看时，登录真的失效才退出账号`() = runTest {
        val problems = problems()
        problems.onUnauthorized(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS)
        advanceUntilIdle()
        assertEquals(listOf(testSession), expired)
        assertNull(error)

        server.account = ServerResult.Failure(ServerError.UNREACHABLE)
        problems.onUnauthorized(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS)
        advanceUntilIdle()
        assertEquals(1, expired.size)
        assertEquals(PlaybackErrorKind.NETWORK, error?.kind)
    }

    @Test
    fun `正在上传诊断报告时不重复上传`() = runTest {
        val problems = problems()
        problems.uploadDiagnostics("a")
        problems.uploadDiagnostics("a")
        assertEquals(DiagnosticsUpload.Uploading, stage.ready?.diagnosticsUpload)
        advanceUntilIdle()
        assertEquals(1, server.uploads)
        assertEquals(DiagnosticsUpload.Done("koi.log"), stage.ready?.diagnosticsUpload)
    }
}
