package io.github.gladtbam.koi.core.data.login

import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.gladtbam.koi.core.data.lan.LanServer
import io.github.gladtbam.koi.core.data.lan.PageLanguage
import io.github.gladtbam.koi.core.model.ServerError
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import kotlinx.coroutines.runBlocking

/** 手机上填的登录信息。不用 data class：自动生成的 toString 会带上密码。 */
class PhoneLoginForm(val address: String, val username: String, val password: String)

sealed interface PhoneLoginResult {
    data class SignedIn(val username: String, val serverName: String) : PhoneLoginResult

    data class Failed(val error: ServerError) : PhoneLoginResult

    /** 服务器的证书通不过验证，电视上正在问要不要信任。 */
    data object AskingCertificate : PhoneLoginResult

    /** 电视已经离开登录页面。 */
    data object Closed : PhoneLoginResult
}

/**
 * 在局域网里开一个登录表单，在手机上输入服务器地址、用户名和密码，由电视登录，不用拿遥控器打字。
 * “用手机登录”页显示时启动，离开时停止。密码只交给 [signIn]，不保存，也不写进日志和网页。
 */
class PhoneLoginServer(tempDir: File) : LanServer("Koi:PhoneLogin", tempDir) {

    @Inject
    constructor(@ApplicationContext context: Context) : this(File(context.cacheDir, "phone-login"))

    /** 表单里先填好的服务器地址，不知道时为空。 */
    @Volatile
    var address: String = ""

    /** 用表单里的信息登录，由电视上的页面提供。 */
    @Volatile
    var signIn: (suspend (PhoneLoginForm) -> PhoneLoginResult)? = null

    private val busy = AtomicBoolean(false)

    override fun answer(request: Request, lang: PageLanguage, input: InputStream, output: OutputStream): Boolean {
        when {
            request.path == "/" && request.method == "GET" -> respondHtml(output, 200, PhoneLoginPage.form(lang, address))
            request.path == "/login" && request.method == "POST" -> login(request, lang, input, output)
            else -> return false
        }
        return true
    }

    private fun login(request: Request, lang: PageLanguage, input: InputStream, output: OutputStream) {
        val fields = receiveForm(request, input) ?: return respondHtml(output, 400, PhoneLoginPage.badRequest(lang))
        val form = PhoneLoginForm(
            address = fields["address"].orEmpty().trim(),
            username = fields["username"].orEmpty().trim(),
            password = fields["password"].orEmpty(),
        )
        if (form.address.isEmpty() || form.username.isEmpty()) {
            return respondHtml(output, 200, PhoneLoginPage.incomplete(lang, form.address, form.username))
        }
        // 一次只登录一个，连点两下提交时第二次不再登录
        if (!busy.compareAndSet(false, true)) return respondHtml(output, 200, PhoneLoginPage.busy(lang))
        val result = try {
            runBlocking { signIn?.invoke(form) } ?: PhoneLoginResult.Closed
        } catch (e: RuntimeException) {
            // 异常信息里可能有服务器地址，只记类型
            Log.w(TAG, "登录出错：${e.javaClass.simpleName}")
            PhoneLoginResult.Failed(ServerError.UNKNOWN)
        } finally {
            busy.set(false)
        }
        respondHtml(output, 200, PhoneLoginPage.result(lang, form.address, form.username, result))
    }

    private companion object {
        const val TAG = "PhoneLoginServer"
    }
}
