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
        <p>${formIntro(lang)}</p>
        <form method="post" action="/upload" enctype="multipart/form-data">
          <input type="file" name="fonts" multiple accept=".ttf,.otf,.ttc,.otc,.zip">
          <button type="submit">${upload(lang)}</button>
        </form>
        ${fontList(lang, fonts)}
        """,
    )

    fun result(lang: PageLanguage, report: FontImportReport, fonts: List<LocalFont>): String = page(
        lang,
        buildString {
            if (report.imported.isNotEmpty()) {
                append("<h2>${imported(lang, report.imported.size)}</h2><ul>")
                report.imported.forEach { append("<li>${escape(fontLabel(lang, it))}</li>") }
                append("</ul>")
            }
            if (report.rejected.isNotEmpty()) {
                append("<h2>${notImported(lang)}</h2><ul>")
                report.rejected.forEach {
                    append("<li>${escape(it.name)}${labelSeparator(lang)}${reason(lang, it.reason)}</li>")
                }
                append("</ul>")
            }
            if (report.imported.isEmpty() && report.rejected.isEmpty()) append("<p>${noFiles(lang)}</p>")
            append("""<p><a href="/">${uploadMore(lang)}</a></p>""")
            append(fontList(lang, fonts))
        },
    )

    fun problem(lang: PageLanguage, problem: UploadProblem): String =
        LanPage.message(lang, title(lang), LanPage.describe(lang, problem, tooLarge(lang)))

    private fun fontList(lang: PageLanguage, fonts: List<LocalFont>): String = buildString {
        append("<h2>${onTv(lang, fonts.size)}</h2>")
        if (fonts.isNotEmpty()) {
            append("<ul>")
            fonts.forEach { append("<li>${escape(fontLabel(lang, it))}</li>") }
            append("</ul>")
        }
    }

    private fun fontLabel(lang: PageLanguage, font: LocalFont): String {
        val first = font.faces.first()
        val name = listOfNotNull(first.family, first.style).joinToString(" ")
        return labelOf(lang, name, font.faces.size, megabytes(font.sizeBytes))
    }

    private fun megabytes(bytes: Long): String = String.format(Locale.ROOT, "%.1f MB", bytes / 1024.0 / 1024.0)

    private fun page(lang: PageLanguage, body: String): String = LanPage.html(lang, title(lang), body)

    private fun title(lang: PageLanguage) = lang.pick("Import fonts to Koi", "导入字体到 Koi", "匯入字型到 Koi")

    private fun formIntro(lang: PageLanguage) = lang.pick(
        "Pick font files (TTF, OTF, TTC) or a fansub group&#39;s zip font pack. You can pick several at once. " +
            "They take effect the next time playback starts.",
        "选择字体文件（TTF、OTF、TTC）或字幕组的 zip 字体包，可一次选择多个。上传后在下次播放时生效。",
        "選擇字型檔案（TTF、OTF、TTC）或字幕組的 zip 字型包，可一次選擇多個。上傳後在下次播放時生效。",
    )

    private fun upload(lang: PageLanguage) = lang.pick("Upload", "上传", "上傳")
    private fun notImported(lang: PageLanguage) = lang.pick("Not imported", "未导入", "未匯入")
    private fun noFiles(lang: PageLanguage) = lang.pick("No files received.", "未收到文件。", "未收到檔案。")
    private fun uploadMore(lang: PageLanguage) = lang.pick("Upload more", "继续上传", "繼續上傳")
    private fun labelSeparator(lang: PageLanguage) = lang.pick(": ", "：", "：")

    private fun tooLarge(lang: PageLanguage) = lang.pick(
        "Files too large: up to 512 MB per upload, 256 MB per file and 64 MB per font.",
        "文件过大：每次最多上传 512 MB，单个文件最多 256 MB，单个字体最多 64 MB。",
        "檔案過大：每次最多上傳 512 MB，單一檔案最多 256 MB，單一字型最多 64 MB。",
    )

    private fun imported(lang: PageLanguage, count: Int) = lang.pick(
        if (count == 1) "Imported 1 font" else "Imported $count fonts",
        "已导入 $count 个字体",
        "已匯入 $count 個字型",
    )

    private fun onTv(lang: PageLanguage, count: Int) = lang.pick(
        if (count == 1) "1 font imported on the TV" else "$count fonts imported on the TV",
        "电视上共有 $count 个导入的字体",
        "電視上共有 $count 個匯入的字型",
    )

    private fun labelOf(lang: PageLanguage, name: String, faces: Int, size: String) = lang.pick(
        if (faces > 1) "$name ($faces faces, $size)" else "$name ($size)",
        if (faces > 1) "$name（等 $faces 个字形，$size）" else "$name（$size）",
        if (faces > 1) "$name（等 $faces 個字形，$size）" else "$name（$size）",
    )

    private fun reason(lang: PageLanguage, reason: FontRejection) = when (reason) {
        FontRejection.NOT_A_FONT -> lang.pick("not a font file", "不是字体文件", "不是字型檔案")
        FontRejection.UNSUPPORTED_FORMAT -> lang.pick(
            "web font format (WOFF), can't be used for subtitles",
            "网页字体格式（WOFF），字幕无法使用",
            "網頁字型格式（WOFF），字幕無法使用",
        )
        FontRejection.TOO_LARGE -> lang.pick("font too large", "字体过大", "字型過大")
        FontRejection.NO_SPACE -> lang.pick("not enough storage on the TV", "电视存储空间不足", "電視儲存空間不足")
        FontRejection.FAILED -> lang.pick("read or write error", "读写出错", "讀寫出錯")
    }
}
