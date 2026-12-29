package io.github.gladtbam.koi.core.data.subtitles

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

/** 一次上传的结果。 */
data class SubtitleUpload(
    val item: SubtitleItem,
    val added: List<LocalSubtitle>,
    val rejected: List<SubtitleImport.Rejected>,
)

/** 在局域网里给正在播的一集收字幕。播放页的“从手机添加字幕”面板显示时启动，离开时停止。 */
class SubtitleUploadServer internal constructor(private val subtitles: LocalSubtitles, tempDir: File) :
    LanServer("Koi:SubtitleUpload", tempDir) {

    @Inject
    constructor(subtitles: LocalSubtitles, @ApplicationContext context: Context) :
        this(subtitles, File(context.cacheDir, "subtitle-upload"))

    /** 正在播的一集。[title] 写在网页上，让传的人知道加给了哪一集。 */
    data class Target(val item: SubtitleItem, val title: String)

    /** 上传的字幕加给哪一集，换集时跟着换；没有时不收。 */
    @Volatile
    var target: Target? = null

    private val _uploads = MutableSharedFlow<SubtitleUpload>(extraBufferCapacity = 8)

    /** 每次上传的结果。 */
    val uploads: SharedFlow<SubtitleUpload> = _uploads.asSharedFlow()

    override fun answer(request: Request, lang: PageLanguage, input: InputStream, output: OutputStream): Boolean {
        val target = target ?: return false
        when {
            request.path == "/" && request.method == "GET" ->
                respondHtml(output, 200, SubtitleUploadPage.form(lang, target.title, subtitles.of(target.item).files))
            request.path == "/upload" && request.method == "POST" -> upload(target, request, lang, input, output)
            else -> return false
        }
        return true
    }

    private fun upload(target: Target, request: Request, lang: PageLanguage, input: InputStream, output: OutputStream) {
        val results = mutableListOf<SubtitleImport>()
        val problem =
            receiveFiles(request, input, output, MAX_UPLOAD_BYTES, LocalSubtitles.MAX_SUP_BYTES) { name, file ->
                results += subtitles.import(target.item, name, file)
            }
        // 传到一半出错时，前面收完的已经存下了
        val upload = SubtitleUpload(
            item = target.item,
            added = results.filterIsInstance<SubtitleImport.Added>().map { it.subtitle },
            rejected = results.filterIsInstance<SubtitleImport.Rejected>(),
        )
        if (results.isNotEmpty()) _uploads.tryEmit(upload)
        when (problem) {
            null -> respondHtml(output, 200, SubtitleUploadPage.result(lang, target.title, upload))
            else -> respondHtml(output, problem.status, SubtitleUploadPage.problem(lang, problem))
        }
    }

    private companion object {
        const val MAX_UPLOAD_BYTES = 512L * 1024 * 1024
    }
}
