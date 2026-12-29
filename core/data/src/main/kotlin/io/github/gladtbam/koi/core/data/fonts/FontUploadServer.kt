package io.github.gladtbam.koi.core.data.fonts

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.gladtbam.koi.core.data.lan.LanServer
import io.github.gladtbam.koi.core.data.lan.PageLanguage
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * 在局域网里收字体。设置里的“导入字体”页显示时启动，离开时停止：在网页上选字体文件或 zip 字体包上传，
 * 存进 [ImportedFonts]。只收字体，别的什么都不做。
 */
class FontUploadServer internal constructor(
    private val fonts: ImportedFonts,
    tempDir: File,
    freeBytes: (File) -> Long = File::getUsableSpace,
) : LanServer("Koi:FontUpload", tempDir, freeBytes) {

    @Inject
    constructor(fonts: ImportedFonts, @ApplicationContext context: Context) :
        this(fonts, File(context.cacheDir, "font-upload"))

    private val _reports = MutableSharedFlow<FontImportReport>(extraBufferCapacity = 8)

    /** 每次上传的结果。 */
    val reports: SharedFlow<FontImportReport> = _reports.asSharedFlow()

    override fun answer(request: Request, lang: PageLanguage, input: InputStream, output: OutputStream): Boolean {
        when {
            request.path == "/" && request.method == "GET" -> respondHtml(
                output,
                200,
                FontUploadPage.form(lang, currentFonts()),
            )
            request.path == "/upload" && request.method == "POST" -> upload(request, lang, input, output)
            else -> return false
        }
        return true
    }

    private fun currentFonts(): List<LocalFont> {
        fonts.fonts.value?.let { return it }
        fonts.refresh()
        return fonts.fonts.value.orEmpty()
    }

    private fun upload(request: Request, lang: PageLanguage, input: InputStream, output: OutputStream) {
        var report = FontImportReport(emptyList(), emptyList())
        val problem = receiveFiles(request, input, output, MAX_UPLOAD_BYTES, MAX_FILE_BYTES) { name, file ->
            report += fonts.import(name, file)
        }
        // 传到一半出错时，前面收完的字体已经导入了
        if (problem == null || report.imported.isNotEmpty()) _reports.tryEmit(report)
        when (problem) {
            null -> respondHtml(output, 200, FontUploadPage.result(lang, report, currentFonts()))
            else -> respondHtml(output, problem.status, FontUploadPage.problem(lang, problem))
        }
    }

    private companion object {
        /** 一次上传最多这么多；单个文件（主要是 zip 字体包）最多 [MAX_FILE_BYTES]。 */
        const val MAX_UPLOAD_BYTES = 512L * 1024 * 1024
        const val MAX_FILE_BYTES = 256L * 1024 * 1024
    }
}
