package io.github.gladtbam.koi.core.data.subtitles

import io.github.gladtbam.koi.core.data.lan.LanPage
import io.github.gladtbam.koi.core.data.lan.LanPage.escape
import io.github.gladtbam.koi.core.data.lan.PageLanguage
import io.github.gladtbam.koi.core.data.lan.UploadProblem

/** 手机或电脑浏览器里看到的字幕上传页面。 */
internal object SubtitleUploadPage {

    fun form(lang: PageLanguage, title: String, files: List<LocalSubtitle>): String = page(
        lang,
        buildString {
            append("<p><strong>${escape(title)}</strong></p>")
            // 不限制能选的扩展名：手机上不认识 .ass，限制了反而选不了
            append(
                """
                <p>${intro(lang)}</p>
                <form method="post" action="/upload" enctype="multipart/form-data">
                  <input type="file" name="subtitles" multiple>
                  <button type="submit">${lang.pick("Upload", "上传", "上傳")}</button>
                </form>
                """,
            )
            if (files.isNotEmpty()) {
                append("<h2>${lang.pick("Already added", "已添加", "已新增")}</h2><ul>")
                files.forEach { append("<li>${escape(it.name)}</li>") }
                append("</ul>")
            }
        },
    )

    fun result(lang: PageLanguage, title: String, upload: SubtitleUpload): String = page(
        lang,
        buildString {
            append("<p><strong>${escape(title)}</strong></p>")
            if (upload.added.isNotEmpty()) {
                append("<h2>${lang.pick("Added", "已添加", "已新增")}</h2><ul>")
                upload.added.forEach { append("<li>${escape(it.name)}</li>") }
                append("</ul><p>${done(lang)}</p>")
            }
            if (upload.rejected.isNotEmpty()) {
                append("<h2>${lang.pick("Not added", "未添加", "未新增")}</h2><ul>")
                upload.rejected.forEach {
                    append("<li>${escape(it.name)}${lang.pick(": ", "：", "：")}${reason(lang, it.reason)}</li>")
                }
                append("</ul>")
            }
            if (upload.added.isEmpty() && upload.rejected.isEmpty()) {
                append("<p>${lang.pick("No files received.", "未收到文件。", "未收到檔案。")}</p>")
            }
            // 收到以后电视上的面板随着换字幕收起，网页也跟着关了
            if (upload.added.isEmpty()) append("""<p><a href="/">${lang.pick("Try again", "重新选择", "重新選擇")}</a></p>""")
        },
    )

    fun problem(lang: PageLanguage, problem: UploadProblem): String =
        LanPage.message(lang, heading(lang), LanPage.describe(lang, problem, reason(lang, SubtitleRejection.TOO_LARGE)))

    private fun intro(lang: PageLanguage) = lang.pick(
        "Pick subtitle files (ASS, SRT, VTT or SUP) for this video. They stay on the TV and are not sent to your " +
            "media server.",
        "选择这个视频的字幕文件（ASS、SRT、VTT 或 SUP）。字幕只保存在电视上，不会上传到媒体服务器。",
        "選擇這部影片的字幕檔案（ASS、SRT、VTT 或 SUP）。字幕只儲存在電視上，不會上傳到媒體伺服器。",
    )

    private fun done(lang: PageLanguage) = lang.pick(
        "The TV is switching to it now. To add more, open \"Add subtitles from phone\" on the TV again.",
        "电视正在切换到新字幕。如需继续添加，请在电视上重新打开“从手机添加字幕”。",
        "電視正在切換到新字幕。如需繼續新增，請在電視上重新開啟「從手機新增字幕」。",
    )

    private fun reason(lang: PageLanguage, reason: SubtitleRejection): String = when (reason) {
        SubtitleRejection.NOT_A_SUBTITLE ->
            lang.pick("not a supported subtitle file", "不是支持的字幕文件", "不是支援的字幕檔案")
        SubtitleRejection.TOO_LARGE -> lang.pick(
            "File too large: up to 24 MB for text subtitles and 256 MB for SUP",
            "文件过大：文字字幕最多 24 MB，SUP 最多 256 MB",
            "檔案過大：文字字幕最多 24 MB，SUP 最多 256 MB",
        )
        SubtitleRejection.NO_SPACE ->
            lang.pick("not enough storage on the TV", "电视存储空间不足", "電視儲存空間不足")
        SubtitleRejection.FAILED -> lang.pick("read or write error", "读写出错", "讀寫出錯")
    }

    private fun heading(lang: PageLanguage) = lang.pick("Add subtitles to Koi", "给 Koi 添加字幕", "新增字幕到 Koi")

    private fun page(lang: PageLanguage, body: String): String = LanPage.html(lang, heading(lang), body)
}
