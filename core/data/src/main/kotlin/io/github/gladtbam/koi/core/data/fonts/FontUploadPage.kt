package io.github.gladtbam.koi.core.data.fonts

import java.util.Locale

/**
 * 手机或电脑浏览器里看到的上传页面。看页面的人用的是手机或电脑，所以语言跟着浏览器走（[PageLanguage]），
 * 不跟着电视的界面语言。
 */
internal object FontUploadPage {

    fun form(lang: PageLanguage, fonts: List<LocalFont>): String = page(
        lang,
        """
        <p>${lang.text.formIntro}</p>
        <form method="post" action="/upload" enctype="multipart/form-data">
          <input type="file" name="fonts" multiple accept=".ttf,.otf,.ttc,.otc,.zip">
          <button type="submit">${lang.text.upload}</button>
        </form>
        ${fontList(lang, fonts)}
        """,
    )

    fun result(lang: PageLanguage, report: FontImportReport, fonts: List<LocalFont>): String = page(
        lang,
        buildString {
            val text = lang.text
            if (report.imported.isNotEmpty()) {
                append("<h2>${text.imported(report.imported.size)}</h2><ul>")
                report.imported.forEach { append("<li>${escape(fontLabel(lang, it))}</li>") }
                append("</ul>")
            }
            if (report.rejected.isNotEmpty()) {
                append("<h2>${text.notImported}</h2><ul>")
                report.rejected.forEach { append("<li>${escape(it.name)}${text.labelSeparator}${text.reason(it.reason)}</li>") }
                append("</ul>")
            }
            if (report.imported.isEmpty() && report.rejected.isEmpty()) append("<p>${text.noFiles}</p>")
            append("""<p><a href="/">${text.uploadMore}</a></p>""")
            append(fontList(lang, fonts))
        },
    )

    fun error(lang: PageLanguage, message: String): String =
        page(lang, """<p>${escape(message)}</p><p><a href="/">${lang.text.back}</a></p>""")

    private fun fontList(lang: PageLanguage, fonts: List<LocalFont>): String = buildString {
        append("<h2>${lang.text.onTv(fonts.size)}</h2>")
        if (fonts.isNotEmpty()) {
            append("<ul>")
            fonts.forEach { append("<li>${escape(fontLabel(lang, it))}</li>") }
            append("</ul>")
        }
    }

    private fun fontLabel(lang: PageLanguage, font: LocalFont): String {
        val first = font.faces.first()
        val name = listOfNotNull(first.family, first.style).joinToString(" ")
        return lang.text.fontLabel(name, font.faces.size, megabytes(font.sizeBytes))
    }

    private fun megabytes(bytes: Long): String = String.format(Locale.ROOT, "%.1f MB", bytes / 1024.0 / 1024.0)

    private fun page(lang: PageLanguage, body: String): String = """
        <!DOCTYPE html>
        <html lang="${lang.htmlLang}">
        <head>
        <meta charset="utf-8">
        <meta name="viewport" content="width=device-width, initial-scale=1">
        <title>${lang.text.title}</title>
        <style>
          body { font-family: system-ui, sans-serif; max-width: 40rem; margin: 2rem auto; padding: 0 1rem; line-height: 1.6; }
          form { display: flex; flex-wrap: wrap; gap: .75rem; align-items: center; margin: 1rem 0; }
          button { font-size: 1rem; padding: .4rem 1.2rem; }
          h2 { font-size: 1.1rem; margin-top: 1.5rem; }
        </style>
        </head>
        <body>
        <h1>${lang.text.title}</h1>
        $body
        </body>
        </html>
    """.trimIndent()

    private fun escape(text: String): String =
        text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}

/** 上传页面的语言。 */
internal enum class PageLanguage(val htmlLang: String, val text: PageText) {
    EN("en", PageText.English),
    ZH("zh-CN", PageText.Chinese),
    ;

    companion object {
        /**
         * 按浏览器的 Accept-Language 选：最想要的语言是中文时用中文，其他情况（包括没有这个头）都用英文。
         * 比如 `zh-CN,zh;q=0.9,en;q=0.8` 是中文，`en-US,en;q=0.9,zh;q=0.8` 是英文。
         */
        fun fromAcceptLanguage(header: String?): PageLanguage {
            val preferred = header.orEmpty().split(',')
                .mapNotNull { part ->
                    val pieces = part.split(';').map(String::trim)
                    val tag = pieces.first().lowercase(Locale.ROOT).takeIf { it.isNotEmpty() && it != "*" }
                        ?: return@mapNotNull null
                    val quality = pieces.drop(1).firstNotNullOfOrNull { param ->
                        param.takeIf { it.startsWith("q=") }?.removePrefix("q=")?.toDoubleOrNull()
                    } ?: 1.0
                    (tag to quality).takeIf { quality > 0 }
                }
                // 同样的权重时保持原来的先后
                .sortedByDescending { it.second }
                .firstOrNull()?.first
            return if (preferred == "zh" || preferred?.startsWith("zh-") == true) ZH else EN
        }
    }
}

/** 上传页面上的文字，[PageLanguage] 每种语言一份。 */
internal sealed class PageText {
    abstract val title: String
    abstract val formIntro: String
    abstract val upload: String
    abstract val notImported: String
    abstract val noFiles: String
    abstract val uploadMore: String
    abstract val back: String
    abstract val labelSeparator: String
    abstract val noContentLength: String
    abstract val notMultipart: String
    abstract val interrupted: String
    abstract val tooLarge: String
    abstract fun imported(count: Int): String
    abstract fun onTv(count: Int): String
    abstract fun fontLabel(name: String, faces: Int, size: String): String
    abstract fun reason(reason: FontRejection): String

    data object English : PageText() {
        override val title = "Import fonts to Koi"
        override val formIntro = "Pick font files (TTF, OTF, TTC) or a fansub group&#39;s zip font pack. You can pick several at once. " +
            "They take effect the next time playback starts."
        override val upload = "Upload"
        override val notImported = "Not imported"
        override val noFiles = "No files received."
        override val uploadMore = "Upload more"
        override val back = "Back"
        override val labelSeparator = ": "
        override val noContentLength = "Your browser didn't send the file size. Try another browser."
        override val notMultipart = "Upload with the form on the page."
        override val interrupted = "The upload was interrupted. Try again."
        override val tooLarge = "Files too large: up to 512 MB per upload, 256 MB per file and 64 MB per font."
        override fun imported(count: Int) = if (count == 1) "Imported 1 font" else "Imported $count fonts"
        override fun onTv(count: Int) = if (count == 1) "1 font imported on the TV" else "$count fonts imported on the TV"
        override fun fontLabel(name: String, faces: Int, size: String) =
            if (faces > 1) "$name ($faces faces, $size)" else "$name ($size)"
        override fun reason(reason: FontRejection) = when (reason) {
            FontRejection.NOT_A_FONT -> "not a font file"
            FontRejection.UNSUPPORTED_FORMAT -> "web font format (WOFF), can't be used for subtitles"
            FontRejection.TOO_LARGE -> "font too large"
            FontRejection.NO_SPACE -> "not enough storage on the TV"
            FontRejection.FAILED -> "read or write error"
        }
    }

    data object Chinese : PageText() {
        override val title = "导入字体到 Koi"
        override val formIntro = "选择字体文件（TTF、OTF、TTC）或字幕组的 zip 字体包，可一次选择多个。上传后在下次播放时生效。"
        override val upload = "上传"
        override val notImported = "未导入"
        override val noFiles = "未收到文件。"
        override val uploadMore = "继续上传"
        override val back = "返回"
        override val labelSeparator = "："
        override val noContentLength = "浏览器未提供文件大小，请换用其他浏览器重试。"
        override val notMultipart = "请使用页面上的表单上传。"
        override val interrupted = "上传已中断，请重试。"
        override val tooLarge = "文件过大：每次最多上传 512 MB，单个文件最多 256 MB，单个字体最多 64 MB。"
        override fun imported(count: Int) = "已导入 $count 个字体"
        override fun onTv(count: Int) = "电视上共有 $count 个导入的字体"
        override fun fontLabel(name: String, faces: Int, size: String) =
            if (faces > 1) "$name（等 $faces 个字形，$size）" else "$name（$size）"
        override fun reason(reason: FontRejection) = when (reason) {
            FontRejection.NOT_A_FONT -> "不是字体文件"
            FontRejection.UNSUPPORTED_FORMAT -> "网页字体格式（WOFF），字幕无法使用"
            FontRejection.TOO_LARGE -> "字体过大"
            FontRejection.NO_SPACE -> "电视存储空间不足"
            FontRejection.FAILED -> "读写出错"
        }
    }
}
