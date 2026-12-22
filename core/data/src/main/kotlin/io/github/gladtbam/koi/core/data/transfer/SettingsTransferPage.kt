package io.github.gladtbam.koi.core.data.transfer

import io.github.gladtbam.koi.core.data.lan.LanPage
import io.github.gladtbam.koi.core.data.lan.PageLanguage
import io.github.gladtbam.koi.core.data.lan.UploadProblem

/** 手机或电脑浏览器里看到的导出和导入设置的页面。 */
internal object SettingsTransferPage {

    fun main(lang: PageLanguage): String = page(
        lang,
        """
        <h2>${lang.pick("Export", "导出")}</h2>
        <p>${
            lang.pick(
                "Includes playback settings, text subtitle style, remote keys, home and sidebar layout, font substitution rules " +
                    "and theme. Accounts, server addresses, PINs and imported font files are not included.",
                "包含播放设置、文字字幕样式、遥控器按键、首页和侧栏布局、字体替代规则和主题，不含账号、服务器地址、PIN 和导入的字体文件。",
            )
        }</p>
        <p><a href="/settings.json">${lang.pick("Download settings file", "下载设置文件")}</a></p>
        <h2>${lang.pick("Import", "导入")}</h2>
        <p>${
            lang.pick(
                "Pick a settings file you downloaded earlier. It replaces these settings on the TV. Home layouts are matched by " +
                    "account, so sign in to your accounts on the TV first.",
                "选择之前下载的设置文件，电视上的这些设置会被替换。首页布局按账号对应，请先在电视上登录要用的账号。",
            )
        }</p>
        <form method="post" action="/upload" enctype="multipart/form-data">
          <input type="file" name="settings" accept=".json,application/json" required>
          <button type="submit">${lang.pick("Import", "导入")}</button>
        </form>
        """,
    )

    fun result(lang: PageLanguage, result: SettingsImport): String = message(
        lang,
        when (result) {
            is SettingsImport.Done -> buildString {
                append(lang.pick("Settings imported.", "设置已导入。"))
                val skipped = result.skippedHomeLayouts
                if (skipped > 0) {
                    append(
                        lang.pick(
                            " Home layouts of $skipped account(s) were skipped because they aren't signed in on this TV. " +
                                "Sign in and import again to restore them.",
                            "有 $skipped 个账号未在这台电视上登录，它们的首页布局没有导入；登录后再导入一次即可。",
                        ),
                    )
                }
            }
            SettingsImport.NotSettings -> lang.pick("This isn't a Koi settings file, or it is damaged.", "这不是 Koi 的设置文件，或文件已损坏。")
            SettingsImport.TooNew -> lang.pick(
                "This file comes from a newer version of Koi. Update Koi on the TV and try again.",
                "此文件由更新版本的 Koi 导出，请先更新电视上的 Koi。",
            )
            SettingsImport.Failed -> lang.pick(
                "Couldn't save the settings. Check the storage space on the TV and try again.",
                "设置保存失败，请检查电视的存储空间后重试。",
            )
        },
    )

    fun noFile(lang: PageLanguage): String = message(lang, lang.pick("No file received.", "未收到文件。"))

    fun problem(lang: PageLanguage, problem: UploadProblem): String =
        message(lang, LanPage.describe(lang, problem, tooLarge = lang.pick("This isn't a Koi settings file.", "这不是 Koi 的设置文件。")))

    private fun message(lang: PageLanguage, text: String): String = LanPage.message(lang, title(lang), text)

    private fun page(lang: PageLanguage, body: String): String = LanPage.html(lang, title(lang), body)

    private fun title(lang: PageLanguage): String = lang.pick("Koi settings", "Koi 设置")
}
