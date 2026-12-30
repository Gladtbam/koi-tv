package io.github.gladtbam.koi.server.jellyfin

import android.content.ContextWrapper
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import java.io.IOException
import java.net.ConnectException
import java.net.ServerSocket
import java.net.UnknownHostException
import java.time.format.DateTimeParseException
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.jellyfin.sdk.Jellyfin
import org.jellyfin.sdk.JellyfinOptions
import org.jellyfin.sdk.api.client.exception.ApiClientException
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import org.jellyfin.sdk.api.client.exception.SecureConnectionException
import org.jellyfin.sdk.api.client.exception.TimeoutException
import org.jellyfin.sdk.api.client.extensions.systemApi
import org.jellyfin.sdk.api.okhttp.OkHttpFactory
import org.jellyfin.sdk.discovery.RecommendedServerIssue
import org.jellyfin.sdk.model.ClientInfo
import org.jellyfin.sdk.model.DeviceInfo
import org.jellyfin.sdk.model.ServerVersion
import org.junit.Assert.assertEquals
import org.junit.Test

class JellyfinErrorsTest {

    @Test
    fun `登录时 401 表示密码错误`() {
        assertEquals(ServerError.INVALID_CREDENTIALS, InvalidStatusException(401).toServerError())
    }

    @Test
    fun `发起快速连接时 401 表示功能没开启`() {
        assertEquals(
            ServerError.QUICK_CONNECT_DISABLED,
            InvalidStatusException(401).toServerError(unauthorized = ServerError.QUICK_CONNECT_DISABLED),
        )
    }

    @Test
    fun `网络层错误算作连不上`() {
        assertEquals(ServerError.UNREACHABLE, TimeoutException().toServerError())
        assertEquals(ServerError.UNREACHABLE, ApiClientException("连接被拒绝", IOException()).toServerError())
    }

    @Test
    fun `从 SDK 包着的异常里看出连不上的原因`() {
        val unknownHost = TimeoutException("HTTP host unreachable", UnknownHostException("nas.invalid"))
        assertEquals(ServerError.HOST_NOT_FOUND, unknownHost.toServerError())
        val refused = TimeoutException("", ConnectException("ECONNREFUSED (Connection refused)"))
        val issues = listOf(
            RecommendedServerIssue.ServerUnreachable(unknownHost),
            RecommendedServerIssue.ServerUnreachable(refused),
        )
        assertEquals(ServerError.CONNECTION_REFUSED, issues.toServerError())
        val down = RecommendedServerIssue.MissingSystemInfo(InvalidStatusException(502))
        assertEquals(ServerError.SERVER_DOWN, (issues + down).toServerError())
    }

    @Test
    fun `真的连不上的地址，SDK 照样说得出原因`() = runBlocking {
        val port = ServerSocket(0).use { it.localPort }
        System.setProperty("kotlin-logging-to-android-native", "true")
        val http = OkHttpFactory(OkHttpClient())
        val api = Jellyfin(
            JellyfinOptions(
                context = ContextWrapper(null),
                clientInfo = ClientInfo("Koi", "1.0.0"),
                deviceInfo = DeviceInfo("device", "电视"),
                apiClientFactory = http,
                socketConnectionFactory = http,
                minimumServerVersion = ServerVersion(10, 0, 0, 0),
            ),
        ).createApi(baseUrl = "http://127.0.0.1:$port")
        val result = callJellyfin("test") { ServerResult.Success(api.systemApi.getPublicSystemInfo().content) }
        assertEquals(ServerResult.Failure(ServerError.CONNECTION_REFUSED), result)
    }

    @Test
    fun `证书错误单独提示`() {
        assertEquals(ServerError.SECURE_CONNECTION_FAILED, SecureConnectionException().toServerError())
    }

    @Test
    fun `有候选地址连上了服务器时优先报告它的问题`() {
        val issues = listOf(
            RecommendedServerIssue.ServerUnreachable(TimeoutException()),
            RecommendedServerIssue.UnsupportedServerVersion(ServerVersion(10, 8, 0)),
            RecommendedServerIssue.SecureConnectionFailed(SecureConnectionException()),
        )
        assertEquals(ServerError.UNSUPPORTED_VERSION, issues.toServerError())
    }

    @Test
    fun `其他网站的地址算作不是服务器`() {
        val issues = listOf(
            RecommendedServerIssue.ServerUnreachable(TimeoutException()),
            RecommendedServerIssue.InvalidProductName("Emby Server"),
        )
        assertEquals(ServerError.NOT_A_SERVER, issues.toServerError())
    }

    @Test
    fun `所有候选地址都连不上`() {
        val issues = listOf(
            RecommendedServerIssue.ServerUnreachable(TimeoutException()),
            RecommendedServerIssue.MissingSystemInfo(ApiClientException("连接被拒绝", IOException())),
        )
        assertEquals(ServerError.UNREACHABLE, issues.toServerError())
    }

    @Test
    fun `连不上时 SDK 附带的没有版本号不算`() {
        val unreachable =
            listOf(RecommendedServerIssue.ServerUnreachable(TimeoutException()), RecommendedServerIssue.MissingVersion)
        assertEquals(ServerError.UNREACHABLE, unreachable.withoutImpliedIssues().toServerError())

        // 连上了、回应里没有版本号，才说明不是 Jellyfin
        val noVersion = listOf(RecommendedServerIssue.MissingVersion)
        assertEquals(ServerError.NOT_A_SERVER, noVersion.withoutImpliedIssues().toServerError())
    }

    @Test
    fun `前面的代理不让访问公开信息时，算作不是服务器`() {
        for (status in listOf(401, 403)) {
            val refused = listOf(RecommendedServerIssue.MissingSystemInfo(InvalidStatusException(status)))
            assertEquals(ServerError.NOT_A_SERVER, refused.toServerError())
        }
        val broken = listOf(RecommendedServerIssue.MissingSystemInfo(InvalidStatusException(502)))
        assertEquals(InvalidStatusException(502).toServerError(), broken.toServerError())
    }

    @Test
    fun `没有任何候选地址时算作连不上`() {
        assertEquals(ServerError.UNREACHABLE, emptyList<RecommendedServerIssue>().toServerError())
    }

    @Test
    fun `服务器返回的时间读不出来时算出错，不往外抛`() {
        val result =
            callJellyfin<Unit>("test") { throw DateTimeParseException("Text could not be parsed", "0000-00-00", 0) }
        assertEquals(ServerResult.Failure(ServerError.UNKNOWN), result)
    }
}
