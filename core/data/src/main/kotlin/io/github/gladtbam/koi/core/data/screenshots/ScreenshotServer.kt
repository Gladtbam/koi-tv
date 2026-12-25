package io.github.gladtbam.koi.core.data.screenshots

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.gladtbam.koi.core.data.lan.LanServer
import io.github.gladtbam.koi.core.data.lan.PageLanguage
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import javax.inject.Inject

/** 在局域网里把截图给手机看、下载。播放页的“在手机上查看截图”面板显示时启动，离开时停止。 */
class ScreenshotServer internal constructor(
    private val screenshots: Screenshots,
    tempDir: File,
) : LanServer("Koi:Screenshots", tempDir, maxConnections = MAX_CONNECTIONS) {

    @Inject
    constructor(screenshots: Screenshots, @ApplicationContext context: Context) :
        this(screenshots, File(context.cacheDir, "screenshot-server"))

    override fun answer(request: Request, lang: PageLanguage, input: InputStream, output: OutputStream): Boolean {
        if (request.method != "GET") return false
        if (request.path == "/") {
            respondHtml(output, 200, ScreenshotPage.list(lang, screenshots.list()))
        } else {
            val file = screenshots.find(request.path.removePrefix("/")) ?: return false
            respondFile(output, "image/jpeg", file)
        }
        return true
    }

    private companion object {
        /** 网页上一次有好多张图，浏览器会同时开 6 个连接来取；两台手机一起看也够。 */
        const val MAX_CONNECTIONS = 12
    }
}
