package io.github.gladtbam.koi.core.data.fonts

import java.util.Locale

/** 手机或电脑浏览器里看到的上传页面。 */
internal object FontUploadPage {

    fun form(fonts: List<LocalFont>): String = page(
        """
        <p>选字体文件（TTF、OTF、TTC）或字幕组的 zip 字体包，可以一次选好几个。上传后下次播放时生效。</p>
        <form method="post" action="/upload" enctype="multipart/form-data">
          <input type="file" name="fonts" multiple accept=".ttf,.otf,.ttc,.otc,.zip">
          <button type="submit">上传</button>
        </form>
        ${fontList(fonts)}
        """,
    )

    fun result(report: FontImportReport, fonts: List<LocalFont>): String = page(
        buildString {
            if (report.imported.isNotEmpty()) {
                append("<h2>导入了 ${report.imported.size} 个字体</h2><ul>")
                report.imported.forEach { append("<li>${escape(fontLabel(it))}</li>") }
                append("</ul>")
            }
            if (report.rejected.isNotEmpty()) {
                append("<h2>没有导入</h2><ul>")
                report.rejected.forEach { append("<li>${escape(it.name)}：${reasonText(it.reason)}</li>") }
                append("</ul>")
            }
            if (report.imported.isEmpty() && report.rejected.isEmpty()) append("<p>没有收到文件。</p>")
            append("""<p><a href="/">继续上传</a></p>""")
            append(fontList(fonts))
        },
    )

    fun error(message: String): String = page("""<p>${escape(message)}</p><p><a href="/">返回</a></p>""")

    private fun fontList(fonts: List<LocalFont>): String = buildString {
        append("<h2>电视上已导入 ${fonts.size} 个字体</h2>")
        if (fonts.isNotEmpty()) {
            append("<ul>")
            fonts.forEach { append("<li>${escape(fontLabel(it))}</li>") }
            append("</ul>")
        }
    }

    private fun fontLabel(font: LocalFont): String {
        val first = font.faces.first()
        val name = listOfNotNull(first.family, first.style).joinToString(" ")
        val more = if (font.faces.size > 1) "等 ${font.faces.size} 个字形，" else ""
        return "$name（$more${megabytes(font.sizeBytes)}）"
    }

    fun reasonText(reason: FontRejection): String = when (reason) {
        FontRejection.NOT_A_FONT -> "不是字体文件"
        FontRejection.UNSUPPORTED_FORMAT -> "网页字体格式（WOFF），字幕用不了"
        FontRejection.TOO_LARGE -> "字体太大"
        FontRejection.NO_SPACE -> "电视的存储空间不够"
        FontRejection.FAILED -> "读写出错"
    }

    private fun megabytes(bytes: Long): String = String.format(Locale.ROOT, "%.1f MB", bytes / 1024.0 / 1024.0)

    private fun page(body: String): String = """
        <!DOCTYPE html>
        <html lang="zh-CN">
        <head>
        <meta charset="utf-8">
        <meta name="viewport" content="width=device-width, initial-scale=1">
        <title>导入字体到 Koi</title>
        <style>
          body { font-family: system-ui, sans-serif; max-width: 40rem; margin: 2rem auto; padding: 0 1rem; line-height: 1.6; }
          form { display: flex; flex-wrap: wrap; gap: .75rem; align-items: center; margin: 1rem 0; }
          button { font-size: 1rem; padding: .4rem 1.2rem; }
          h2 { font-size: 1.1rem; margin-top: 1.5rem; }
        </style>
        </head>
        <body>
        <h1>导入字体到 Koi</h1>
        $body
        </body>
        </html>
    """.trimIndent()

    private fun escape(text: String): String =
        text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}
