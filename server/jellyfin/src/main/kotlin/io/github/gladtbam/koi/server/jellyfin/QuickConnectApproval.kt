package io.github.gladtbam.koi.server.jellyfin

import android.util.Log
import io.github.gladtbam.koi.core.model.ServerRoutes
import io.github.gladtbam.koi.core.model.ServerTls
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.server.common.HTTP_NOT_FOUND
import io.github.gladtbam.koi.server.common.HTTP_UNAUTHORIZED
import io.github.gladtbam.koi.server.common.forServer
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** 服务器对一次批准的回答。 */
internal enum class ApprovalAnswer { APPROVED, UNKNOWN_CODE, UNAUTHORIZED, UNREACHABLE, UNEXPECTED }

/**
 * 批准别的设备发起的快速连接。
 *
 * 不用 SDK 的 authorizeQuickConnect：SDK 把每个请求的完整地址写进日志，代码就在地址里。
 */
@Singleton
internal class QuickConnectApproval(private val clients: JellyfinClients, private val http: OkHttpClient) {
    @Inject
    constructor(clients: JellyfinClients, tls: ServerTls, routes: ServerRoutes) : this(
        clients,
        OkHttpClient.Builder().forServer(tls, routes).callTimeout(CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS).build(),
    )

    suspend fun send(session: Session, code: String): ApprovalAnswer = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(
                clients.client(session).createUrl(
                    PATH,
                    queryParameters = mapOf("code" to code, "userId" to session.userId),
                ),
            )
            .header("Authorization", clients.authorizationHeader(session))
            .post(ByteArray(0).toRequestBody())
            .build()
        try {
            http.newCall(request).execute().use { response ->
                when {
                    response.isSuccessful -> when (response.body.string().trim()) {
                        "true" -> ApprovalAnswer.APPROVED
                        "false" -> ApprovalAnswer.UNKNOWN_CODE
                        else -> ApprovalAnswer.UNEXPECTED
                    }
                    response.code == HTTP_NOT_FOUND || response.code == HTTP_BAD_REQUEST -> ApprovalAnswer.UNKNOWN_CODE
                    response.code == HTTP_UNAUTHORIZED -> ApprovalAnswer.UNAUTHORIZED
                    else -> ApprovalAnswer.UNEXPECTED
                }
            }
        } catch (e: IOException) {
            // 异常信息里可能有地址，只记类型
            Log.w(TAG, "批准快速连接时连不上服务器：${e.javaClass.simpleName}")
            ApprovalAnswer.UNREACHABLE
        }
    }

    private companion object {
        const val TAG = "QuickConnectApproval"
        const val PATH = "/QuickConnect/Authorize"
        const val CALL_TIMEOUT_SECONDS = 15L
        const val HTTP_BAD_REQUEST = 400
    }
}
