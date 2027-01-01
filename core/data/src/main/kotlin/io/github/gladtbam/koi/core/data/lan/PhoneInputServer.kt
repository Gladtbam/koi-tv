package io.github.gladtbam.koi.core.data.lan

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.gladtbam.koi.core.model.PhoneField
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import javax.inject.Inject
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * 在局域网里开一个网页，在手机上填电视页面上的输入框，不用拿遥控器一个个选字母。
 *
 * 只在电视上打开了“用手机输入”的面板时开着，收到一份就由电视关掉。收到的内容只填进输入框，用户在电视上保存后才生效：
 * 同一个局域网里的别人也能打开这个网页。内容里可能有密码，不写日志。
 */
class PhoneInputServer(tempDir: File) : LanServer("Koi:PhoneInput", tempDir) {

    @Inject
    constructor(@ApplicationContext context: Context) : this(File(context.cacheDir, "phone-input"))

    /** 要填的输入框，和电视上现在的内容。网页上按这个顺序排。 */
    @Volatile
    var form: Map<PhoneField, String> = emptyMap()

    private val _answers =
        MutableSharedFlow<Map<PhoneField, String>>(
            extraBufferCapacity = 1,
            onBufferOverflow = BufferOverflow.DROP_OLDEST,
        )

    /** 手机上发来的内容，没填的不在里面。 */
    val answers: SharedFlow<Map<PhoneField, String>> = _answers.asSharedFlow()

    override fun answer(request: Request, lang: PageLanguage, input: InputStream, output: OutputStream): Boolean {
        when {
            request.path == "/" && request.method == "GET" ->
                respondHtml(output, 200, PhoneInputPage.form(lang, shown()))
            request.path == "/fill" && request.method == "POST" -> receive(request, lang, input, output)
            else -> return false
        }
        return true
    }

    /** 网页上先填好的内容，见 [PhoneField.shown]。 */
    private fun shown(): Map<PhoneField, String> = form.mapValues { (field, text) -> if (field.shown) text else "" }

    private fun receive(request: Request, lang: PageLanguage, input: InputStream, output: OutputStream) {
        val fields = receiveForm(request, input)
        val filled = form.keys.mapNotNull { field ->
            val text = fields?.get(field.name)?.filterNot(Char::isISOControl)?.trim()?.take(MAX_LENGTH)
            if (text.isNullOrEmpty()) null else field to text
        }.toMap()
        if (filled.isEmpty()) return respondHtml(output, 400, PhoneInputPage.form(lang, shown(), empty = true))
        // 先回应再交给电视：电视收到后就关掉网页，连接也跟着断开
        respondHtml(output, 200, PhoneInputPage.sent(lang))
        _answers.tryEmit(filled)
    }

    private companion object {
        /** 请求头的值（例如 Cloudflare Access 的令牌）可能比较长。 */
        const val MAX_LENGTH = 4096
    }
}
