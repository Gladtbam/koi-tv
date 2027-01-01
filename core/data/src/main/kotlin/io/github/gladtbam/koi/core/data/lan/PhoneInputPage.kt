package io.github.gladtbam.koi.core.data.lan

import io.github.gladtbam.koi.core.model.PhoneField

/** 手机浏览器里看到的“用手机输入”网页。 */
internal object PhoneInputPage {

    /** [fields] 是要填的输入框和先填好的内容；[empty] 表示刚才什么都没填就发送了。 */
    fun form(lang: PageLanguage, fields: Map<PhoneField, String>, empty: Boolean = false): String = LanPage.html(
        lang,
        title(lang),
        """
        <p>${
            lang.pick(
                "What you send is filled in on the TV; fields you leave blank stay as they are. " +
                    "Check it there, then save.",
                "发送后，内容会填到电视上，留空的不变。请在电视上核对后保存。",
                "傳送後，內容會填到電視上，留空的不變。請在電視上核對後儲存。",
            )
        }</p>
        <p>${unencrypted(lang)}</p>
        ${if (empty) """<p class="error">${nothing(lang)}</p>""" else ""}
        <form method="post" action="/fill" autocomplete="off">
          ${fields.entries.joinToString("\n          ") { (field, text) -> input(lang, field, text) }}
          <button type="submit">${lang.pick("Send to TV", "发送到电视", "傳送到電視")}</button>
        </form>
        """,
    )

    fun sent(lang: PageLanguage): String = LanPage.html(
        lang,
        title(lang),
        "<p>" + lang.pick(
            "Filled in on the TV. Check it there, then save. To send something else, " +
                "choose to type on your phone again on the TV.",
            "已填到电视上，请在电视上核对后保存。要重新输入，请在电视上再次选择“用手机输入”。",
            "已填到電視上，請在電視上核對後儲存。要重新輸入，請在電視上再次選擇「用手機輸入」。",
        ) + "</p>",
    )

    private fun title(lang: PageLanguage) = lang.pick("Type for your TV", "用手机输入", "用手機輸入")

    private fun nothing(lang: PageLanguage) = lang.pick("Nothing was filled in.", "没有填写任何内容。", "沒有填寫任何內容。")

    private fun unencrypted(lang: PageLanguage) = lang.pick(
        "The connection to the TV isn't encrypted. Only use this on a network you trust.",
        "到电视的连接没有加密，请只在信任的网络中使用。",
        "到電視的連線沒有加密，請只在信任的網路中使用。",
    )

    private fun input(lang: PageLanguage, field: PhoneField, text: String): String {
        val type = if (field == PhoneField.PROXY_PASSWORD) "password" else "text"
        return """<label>${LanPage.escape(label(lang, field))}""" +
            """<input type="$type" name="${field.name}" value="${LanPage.escape(text)}" """ +
            """autocomplete="off" autocapitalize="none" autocorrect="off" spellcheck="false"></label>"""
    }

    private fun label(lang: PageLanguage, field: PhoneField): String = when (field) {
        PhoneField.NAME -> lang.pick("Name", "名称", "名稱")
        PhoneField.KEYWORDS -> lang.pick("Keywords", "关键词", "關鍵字")
        PhoneField.DNS_ADDRESS -> lang.pick("Encrypted DNS address", "加密 DNS 地址", "加密 DNS 位址")
        PhoneField.MIRROR_ADDRESS -> lang.pick("Mirror address", "镜像地址", "鏡像位址")
        PhoneField.MAC_ADDRESS -> lang.pick("MAC address", "MAC 地址", "MAC 位址")
        PhoneField.SERVER_ADDRESS -> lang.pick("Server address", "服务器地址", "伺服器位址")
        PhoneField.HEADER_NAME -> lang.pick("Header name", "请求头名称", "請求標頭名稱")
        PhoneField.HEADER_VALUE -> lang.pick("Header value", "请求头的值", "請求標頭的值")
        PhoneField.PROXY_ADDRESS -> lang.pick("Proxy address", "代理地址", "代理伺服器位址")
        PhoneField.PROXY_USER -> lang.pick("User name (optional)", "用户名（选填）", "使用者名稱（選填）")
        PhoneField.PROXY_PASSWORD -> lang.pick("Password (optional)", "密码（选填）", "密碼（選填）")
    }
}
