package io.github.gladtbam.koi.core.data.transfer

import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.gladtbam.koi.core.data.lan.LanServer
import io.github.gladtbam.koi.core.data.lan.PageLanguage
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.runBlocking
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.LocalDate
import javax.inject.Inject

/** 在局域网里下载和上传设置文件（[SettingsTransfer]）。设置里的“导出和导入设置”页显示时启动，离开时停止。 */
class SettingsTransferServer internal constructor(
    private val transfer: SettingsTransfer,
    tempDir: File,
    private val today: () -> LocalDate = LocalDate::now,
) : LanServer("Koi:SettingsTransfer", tempDir) {

    @Inject
    constructor(transfer: SettingsTransfer, @ApplicationContext context: Context) :
        this(transfer, File(context.cacheDir, "settings-transfer"))

    private val _imports = MutableSharedFlow<SettingsImport>(extraBufferCapacity = 8)

    /** 每次导入的结果。 */
    val imports: SharedFlow<SettingsImport> = _imports.asSharedFlow()

    override fun answer(request: Request, lang: PageLanguage, input: InputStream, output: OutputStream): Boolean {
        when {
            request.path == "/" && request.method == "GET" -> respondHtml(output, 200, SettingsTransferPage.main(lang))
            request.path == "/settings.json" && request.method == "GET" -> respond(
                output,
                200,
                "application/json",
                runBlocking { transfer.export() },
                headers = mapOf("Content-Disposition" to "attachment; filename=\"koi-settings-${today()}.json\""),
            )
            request.path == "/upload" && request.method == "POST" -> upload(request, lang, input, output)
            else -> return false
        }
        return true
    }

    private fun upload(request: Request, lang: PageLanguage, input: InputStream, output: OutputStream) {
        var result: SettingsImport? = null
        val problem = receiveFiles(request, input, output, MAX_BYTES, MAX_BYTES) { _, file ->
            // 只选得了一个文件；真发来几个时只看第一个
            if (result == null) result = import(file.readBytes())
        }
        result?.let(_imports::tryEmit)
        when {
            result != null -> respondHtml(output, 200, SettingsTransferPage.result(lang, result))
            problem != null -> respondHtml(output, problem.status, SettingsTransferPage.problem(lang, problem))
            else -> respondHtml(output, 200, SettingsTransferPage.noFile(lang))
        }
    }

    private fun import(bytes: ByteArray): SettingsImport = try {
        runBlocking { transfer.import(bytes) }
    } catch (e: IOException) {
        Log.w(TAG, "设置存不进去", e)
        SettingsImport.Failed
    }

    private companion object {
        const val TAG = "SettingsTransferServer"

        /** 设置文件只有几 KB。 */
        const val MAX_BYTES = 1024L * 1024
    }
}
