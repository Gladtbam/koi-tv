package io.github.gladtbam.koi.core.data.transfer

import io.github.gladtbam.koi.core.data.lan.LanPage
import io.github.gladtbam.koi.core.data.lan.PageLanguage
import io.github.gladtbam.koi.core.data.lan.UploadProblem

/** 手机或电脑浏览器里看到的导出和导入设置的页面。 */
internal object SettingsTransferPage {

    fun main(lang: PageLanguage): String = page(
        lang,
        """
        <h2>${lang.pick("Export", "导出", "匯出")}</h2>
        <p>${
            lang.pick(
                "Includes playback settings, text subtitle style, remote keys, home and sidebar layout, font substitution rules, " +
                    "theme, title display, poster size and interface size. Accounts, server addresses, PINs and imported font files are not included.",
                "包含播放设置、文字字幕样式、遥控器按键、首页和侧栏布局、字体替代规则、主题、片名显示方式、海报和界面大小，不含账号、服务器地址、PIN 和导入的字体文件。",
                "包含播放設定、文字字幕樣式、遙控器按鍵、首頁和側邊欄版面配置、字型替代規則、主題、片名顯示方式、海報和介面大小，不含帳號、伺服器位址、PIN 和匯入的字型檔案。",
            )
        }</p>
        <p><a href="/settings.json">${lang.pick("Download settings file", "下载设置文件", "下載設定檔案")}</a></p>
        <h2>${lang.pick("Import", "导入", "匯入")}</h2>
        <p>${
            lang.pick(
                "Pick a settings file you downloaded earlier. It replaces these settings on the TV. Home layouts are matched by " +
                    "account, so sign in to your accounts on the TV first.",
                "选择之前下载的设置文件，电视上的这些设置会被替换。首页布局按账号对应，请先在电视上登录要用的账号。",
                "選擇之前下載的設定檔案，電視上的這些設定會被替換。首頁版面配置按帳號對應，請先在電視上登入要用的帳號。",
            )
        }</p>
        <form method="post" action="/upload" enctype="multipart/form-data">
          <input type="file" name="settings" accept=".json,application/json" required>
          <button type="submit">${lang.pick("Import", "导入", "匯入")}</button>
        </form>
        """,
    )

    fun result(lang: PageLanguage, result: SettingsImport): String = message(
        lang,
        when (result) {
            is SettingsImport.Done -> buildString {
                append(lang.pick("Settings imported.", "设置已导入。", "設定已匯入。"))
                val skipped = result.skippedHomeLayouts
                if (skipped > 0) {
                    append(
                        lang.pick(
                            " Home layouts of $skipped account(s) were skipped because they aren't signed in on this " +
                                "TV. " +
                                "Sign in and import again to restore them.",
                            "有 $skipped 个账号未在这台电视上登录，它们的首页布局没有导入；登录后再导入一次即可。",
                            "有 $skipped 個帳號未在這台電視上登入，它們的首頁版面配置沒有匯入；登入後再匯入一次即可。",
                        ),
                    )
                }
            }
            SettingsImport.NotSettings -> lang.pick(
                "This isn't a Koi settings file, or it is damaged.",
                "这不是 Koi 的设置文件，或文件已损坏。",
                "這不是 Koi 的設定檔案，或檔案已損壞。",
            )
            SettingsImport.TooNew -> lang.pick(
                "This file comes from a newer version of Koi. Update Koi on the TV and try again.",
                "此文件由更新版本的 Koi 导出，请先更新电视上的 Koi。",
                "此檔案由更新版本的 Koi 匯出，請先更新電視上的 Koi。",
            )
            SettingsImport.Failed -> lang.pick(
                "Couldn't save the settings. Check the storage space on the TV and try again.",
                "设置保存失败，请检查电视的存储空间后重试。",
                "設定儲存失敗，請檢查電視的儲存空間後重試。",
            )
        },
    )

    fun noFile(lang: PageLanguage): String = message(lang, lang.pick("No file received.", "未收到文件。", "未收到檔案。"))

    fun problem(lang: PageLanguage, problem: UploadProblem): String {
        val tooLarge = lang.pick("This isn't a Koi settings file.", "这不是 Koi 的设置文件。", "這不是 Koi 的設定檔案。")
        return message(lang, LanPage.describe(lang, problem, tooLarge))
    }

    private fun message(lang: PageLanguage, text: String): String = LanPage.message(lang, title(lang), text)

    private fun page(lang: PageLanguage, body: String): String = LanPage.html(lang, title(lang), body)

    private fun title(lang: PageLanguage): String = lang.pick("Koi settings", "Koi 设置", "Koi 設定")
}
