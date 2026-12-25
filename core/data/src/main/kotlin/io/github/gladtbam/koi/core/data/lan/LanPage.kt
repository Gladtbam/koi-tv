package io.github.gladtbam.koi.core.data.lan

import java.util.Locale

/** 局域网网页共用的外壳和文字。 */
internal object LanPage {

    /** 整个网页。[title] 和 [body] 是 HTML，来自用户的文字要先 [escape]。 */
    fun html(lang: PageLanguage, title: String, body: String): String = """
        <!DOCTYPE html>
        <html lang="${lang.htmlLang}">
        <head>
        <meta charset="utf-8">
        <meta name="viewport" content="width=device-width, initial-scale=1">
        <title>$title</title>
        <style>
          body { font-family: system-ui, sans-serif; max-width: 40rem; margin: 2rem auto; padding: 0 1rem; line-height: 1.6; }
          form { display: flex; flex-wrap: wrap; gap: .75rem; align-items: center; margin: 1rem 0; }
          button { font-size: 1rem; padding: .4rem 1.2rem; }
          label, details { flex-basis: 100%; }
          input[type=text], input[type=password], textarea { display: block; width: 100%; box-sizing: border-box; font-size: 1rem; padding: .5rem; }
          .error { color: #b3261e; }
          figure { margin: 1.5rem 0; }
          img { max-width: 100%; }
          h2 { font-size: 1.1rem; margin-top: 1.5rem; }
        </style>
        </head>
        <body>
        <h1>$title</h1>
        $body
        </body>
        </html>
    """.trimIndent()

    /** 只有一句话和“返回”链接的页面。 */
    fun message(lang: PageLanguage, title: String, message: String): String =
        html(lang, title, """<p>${escape(message)}</p><p><a href="/">${lang.pick("Back", "返回", "返回")}</a></p>""")

    /** [problem] 的说明。文件过大时各页面的上限不同，由 [tooLarge] 给出。 */
    fun describe(lang: PageLanguage, problem: UploadProblem, tooLarge: String): String = when (problem) {
        UploadProblem.NO_LENGTH ->
            lang.pick(
                "Your browser didn't send the file size. Try another browser.",
                "浏览器未提供文件大小，请换用其他浏览器重试。",
                "瀏覽器未提供檔案大小，請換用其他瀏覽器重試。",
            )
        UploadProblem.NOT_MULTIPART -> lang.pick(
            "Upload with the form on the page.",
            "请使用页面上的表单上传。",
            "請使用頁面上的表單上傳。",
        )
        UploadProblem.INTERRUPTED -> lang.pick(
            "The upload was interrupted. Try again.",
            "上传已中断，请重试。",
            "上傳已中斷，請重試。",
        )
        UploadProblem.TOO_LARGE -> tooLarge
        UploadProblem.TOO_MANY -> lang.pick(
            "Upload up to ${LanServer.MAX_PARTS} files at a time.",
            "一次最多上传 ${LanServer.MAX_PARTS} 个文件。",
            "一次最多上傳 ${LanServer.MAX_PARTS} 個檔案。",
        )
        UploadProblem.NO_SPACE -> lang.pick(
            "Not enough storage space on the TV. Free up some space and try again.",
            "电视存储空间不足，请清理后重试。",
            "電視儲存空間不足，請清理後重試。",
        )
    }

    fun escape(text: String): String =
        text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}

/** 上传没有收完的原因，[status] 是 HTTP 状态码。 */
internal enum class UploadProblem(val status: Int) {
    NO_LENGTH(411),
    TOO_LARGE(413),
    NOT_MULTIPART(400),
    INTERRUPTED(400),
    TOO_MANY(413),
    NO_SPACE(507),
}

/** 局域网网页的语言。看网页的人用的是手机或电脑，所以跟着浏览器走，不跟着电视的界面语言。 */
internal enum class PageLanguage(val htmlLang: String) {
    EN("en"),
    ZH("zh-CN"),
    ZH_HANT("zh-Hant"),
    ;

    fun pick(en: String, zh: String, zhHant: String): String = when (this) {
        EN -> en
        ZH -> zh
        ZH_HANT -> zhHant
    }

    companion object {
        private val TRADITIONAL = setOf("hant", "tw", "hk", "mo")

        /**
         * 按浏览器的 Accept-Language 选：最想要的语言是中文时用中文，其他情况（包括没有这个头）都用英文。
         * 台湾、香港、澳门或者写明了 Hant 的用繁体，其他中文用简体。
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
            val parts = preferred.orEmpty().split('-')
            return when {
                parts.first() != "zh" -> EN
                "hans" !in parts && parts.any { it in TRADITIONAL } -> ZH_HANT
                else -> ZH
            }
        }
    }
}
