package io.github.gladtbam.koi.core.data.screenshots

import io.github.gladtbam.koi.core.data.lan.LanPage
import io.github.gladtbam.koi.core.data.lan.LanPage.escape
import io.github.gladtbam.koi.core.data.lan.PageLanguage
import java.io.File
import java.util.Locale

/** 手机或电脑浏览器里看到的截图页面。 */
internal object ScreenshotPage {

    fun list(lang: PageLanguage, files: List<File>): String = LanPage.html(
        lang,
        lang.pick("Screenshots from Koi", "Koi 的截图", "Koi 的截圖"),
        buildString {
            if (files.isEmpty()) {
                append("<p>${lang.pick("There are no screenshots on the TV yet.", "电视上还没有截图。", "電視上還沒有截圖。")}</p>")
                return@buildString
            }
            append("<p>${intro(lang)}</p>")
            files.forEach { file ->
                val name = escape(file.name)
                append(
                    """
                    <figure>
                      <a href="/$name" download="$name"><img src="/$name" alt="$name" loading="lazy"></a>
                      <figcaption>$name · ${megabytes(file.length())} MB</figcaption>
                    </figure>
                    """,
                )
            }
        },
    )

    private fun intro(lang: PageLanguage) = lang.pick(
        "Tap a picture to download it. The TV deletes screenshots after ${Screenshots.MAX_AGE_DAYS} days.",
        "点按图片即可下载。截图在电视上保留 ${Screenshots.MAX_AGE_DAYS} 天，之后自动删除。",
        "點按圖片即可下載。截圖在電視上保留 ${Screenshots.MAX_AGE_DAYS} 天，之後自動刪除。",
    )

    private fun megabytes(bytes: Long): String = String.format(Locale.ROOT, "%.1f", bytes / 1_000_000.0)
}
