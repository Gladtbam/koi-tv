package io.github.gladtbam.koi.core.data.search

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.gladtbam.koi.core.data.lan.LanServer
import io.github.gladtbam.koi.core.data.lan.PageLanguage
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import javax.inject.Inject
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/** 手机上输入的搜索词。[submit] 为 true 时按了“搜索”，不用等输入停下来。 */
data class PhoneQuery(val text: String, val submit: Boolean)

/**
 * 在局域网里开一个输入框，在手机上打字，电视的搜索页边输入边出结果，不用拿遥控器一个个选字母。
 * 搜索页显示时启动，离开时停止。输入的内容只交给搜索页，不写进日志。
 */
class SearchInputServer(tempDir: File) : LanServer("Koi:SearchInput", tempDir) {

    @Inject
    constructor(@ApplicationContext context: Context) : this(File(context.cacheDir, "search-input"))

    /** 电视上现在输入的内容，网页打开时先填好。 */
    @Volatile
    var current: String = ""

    private val _queries =
        MutableSharedFlow<PhoneQuery>(extraBufferCapacity = 8, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** 手机上每次发来的内容，按先后顺序。 */
    val queries: SharedFlow<PhoneQuery> = _queries.asSharedFlow()

    override fun answer(request: Request, lang: PageLanguage, input: InputStream, output: OutputStream): Boolean {
        when {
            request.path == "/" && request.method == "GET" -> respondHtml(
                output,
                200,
                SearchInputPage.form(lang, current),
            )
            request.path == "/query" && request.method == "POST" -> receive(request, lang, input, output)
            else -> return false
        }
        return true
    }

    private fun receive(request: Request, lang: PageLanguage, input: InputStream, output: OutputStream) {
        val fields = receiveForm(request, input)
        val text = fields?.get("text")?.filterNot(Char::isISOControl)?.take(MAX_LENGTH)
            ?: return respondHtml(output, 400, SearchInputPage.form(lang, current))
        _queries.tryEmit(PhoneQuery(text, submit = "submit" in fields))
        // 网页上的脚本只看成没成功；浏览器不运行脚本时按“搜索”提交整个表单，要再给它一页
        if ("script" in fields) {
            respond(output, 200, "text/plain", ByteArray(0))
        } else {
            respondHtml(output, 200, SearchInputPage.form(lang, text))
        }
    }

    private companion object {
        /** 片名不会这么长。 */
        const val MAX_LENGTH = 100
    }
}
