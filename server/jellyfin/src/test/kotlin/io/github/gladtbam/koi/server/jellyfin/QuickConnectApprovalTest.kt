package io.github.gladtbam.koi.server.jellyfin

import com.sun.net.httpserver.HttpServer
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import java.net.InetAddress
import java.net.InetSocketAddress
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class QuickConnectApprovalTest {

    private var status = 200
    private var body = "true"
    private val received = mutableListOf<String>()

    private val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
        createContext("/") { exchange ->
            val signedIn = "Token=\"token\"" in exchange.requestHeaders.getFirst("Authorization").orEmpty()
            received += "${exchange.requestMethod} ${exchange.requestURI} $signedIn"
            val bytes = body.toByteArray()
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        start()
    }

    @After
    fun tearDown() = server.stop(0)

    private val session = Session(
        server = ServerInfo(
            "server",
            "NAS",
            "10.11.0",
            ServerType.JELLYFIN,
            "http://127.0.0.1:${server.address.port}/media",
        ),
        userId = "00000000-0000-0000-0000-000000000099",
        userName = "koi",
        accessToken = "token",
    )

    private val approval = QuickConnectApproval(FakeJellyfinApi { "" }.clients, OkHttpClient())

    private fun answer(status: Int, body: String): ApprovalAnswer {
        this.status = status
        this.body = body
        return runBlocking { approval.send(session, "123456") }
    }

    @Test
    fun `带着令牌提交代码和用户`() {
        assertEquals(ApprovalAnswer.APPROVED, answer(200, "true"))
        assertEquals(
            listOf("POST /media/QuickConnect/Authorize?code=123456&userId=00000000-0000-0000-0000-000000000099 true"),
            received,
        )
    }

    @Test
    fun `没有这个代码`() {
        assertEquals(ApprovalAnswer.UNKNOWN_CODE, answer(404, "\"Unable to find request\""))
        assertEquals(ApprovalAnswer.UNKNOWN_CODE, answer(400, ""))
        assertEquals(ApprovalAnswer.UNKNOWN_CODE, answer(200, "false"))
    }

    @Test
    fun `其他回答都不当作批准了`() {
        assertEquals(ApprovalAnswer.UNAUTHORIZED, answer(401, "Quick connect is not active"))
        assertEquals(ApprovalAnswer.UNEXPECTED, answer(500, ""))
        // 前面的代理返回了登录网页
        assertEquals(ApprovalAnswer.UNEXPECTED, answer(200, "<html></html>"))
        server.stop(0)
        assertEquals(ApprovalAnswer.UNREACHABLE, answer(200, "true"))
    }

    @Test
    fun `关了快速连接时也是 401，不当成令牌失效`() {
        status = 401
        fun approve(quickConnectEnabled: Boolean) = runBlocking {
            JellyfinAuthenticator(
                FakeJellyfinApi { "$quickConnectEnabled" }.jellyfin,
                approval,
                JellyfinWhereabouts(OkHttpClient()),
            ).approveQuickConnect(session, "123456")
        }
        assertEquals(ServerResult.Failure(ServerError.QUICK_CONNECT_DISABLED), approve(quickConnectEnabled = false))
        assertEquals(ServerResult.Failure(ServerError.SESSION_EXPIRED), approve(quickConnectEnabled = true))
    }
}
