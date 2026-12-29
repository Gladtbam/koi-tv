package io.github.gladtbam.koi.core.data.fonts

import io.github.gladtbam.koi.core.data.lan.LanPage
import io.github.gladtbam.koi.core.data.lan.LanPage.escape
import io.github.gladtbam.koi.core.data.lan.PageLanguage
import io.github.gladtbam.koi.core.data.lan.UploadProblem
import java.util.Locale

/**
 * 手机或电脑浏览器里看到的字体上传页面。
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
                report.rejected.forEach {
                    append("<li>${escape(it.name)}${text.labelSeparator}${text.reason(it.reason)}</li>")
                }
                append("</ul>")
            }
            if (report.imported.isEmpty() && report.rejected.isEmpty()) append("<p>${text.noFiles}</p>")
            append("""<p><a href="/">${text.uploadMore}</a></p>""")
            append(fontList(lang, fonts))
        },
    )

    fun problem(lang: PageLanguage, problem: UploadProblem): String =
        LanPage.message(lang, lang.text.title, LanPage.describe(lang, problem, lang.text.tooLarge))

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

    private fun page(lang: PageLanguage, body: String): String = LanPage.html(lang, lang.text.title, body)

    private val PageLanguage.text: PageText
        get() = when (this) {
            PageLanguage.EN -> PageText.English
            PageLanguage.ZH -> PageText.Chinese
            PageLanguage.ZH_HANT -> PageText.TraditionalChinese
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
    abstract val labelSeparator: String
    abstract val tooLarge: String
    abstract fun imported(count: Int): String
    abstract fun onTv(count: Int): String
    abstract fun fontLabel(name: String, faces: Int, size: String): String
    abstract fun reason(reason: FontRejection): String

    data object English : PageText() {
        override val title = "Import fonts to Koi"
        override val formIntro =
            "Pick font files (TTF, OTF, TTC) or a fansub group&#39;s zip font pack. You can pick several at once. " +
                "They take effect the next time playback starts."
        override val upload = "Upload"
        override val notImported = "Not imported"
        override val noFiles = "No files received."
        override val uploadMore = "Upload more"
        override val labelSeparator = ": "
        override val tooLarge = "Files too large: up to 512 MB per upload, 256 MB per file and 64 MB per font."
        override fun imported(count: Int) = if (count == 1) "Imported 1 font" else "Imported $count fonts"
        override fun onTv(count: Int) =
            if (count == 1) "1 font imported on the TV" else "$count fonts imported on the TV"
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
        override val labelSeparator = "："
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

    data object TraditionalChinese : PageText() {
        override val title = "匯入字型到 Koi"
        override val formIntro = "選擇字型檔案（TTF、OTF、TTC）或字幕組的 zip 字型包，可一次選擇多個。上傳後在下次播放時生效。"
        override val upload = "上傳"
        override val notImported = "未匯入"
        override val noFiles = "未收到檔案。"
        override val uploadMore = "繼續上傳"
        override val labelSeparator = "："
        override val tooLarge = "檔案過大：每次最多上傳 512 MB，單一檔案最多 256 MB，單一字型最多 64 MB。"
        override fun imported(count: Int) = "已匯入 $count 個字型"
        override fun onTv(count: Int) = "電視上共有 $count 個匯入的字型"
        override fun fontLabel(name: String, faces: Int, size: String) =
            if (faces > 1) "$name（等 $faces 個字形，$size）" else "$name（$size）"
        override fun reason(reason: FontRejection) = when (reason) {
            FontRejection.NOT_A_FONT -> "不是字型檔案"
            FontRejection.UNSUPPORTED_FORMAT -> "網頁字型格式（WOFF），字幕無法使用"
            FontRejection.TOO_LARGE -> "字型過大"
            FontRejection.NO_SPACE -> "電視儲存空間不足"
            FontRejection.FAILED -> "讀寫出錯"
        }
    }
}
