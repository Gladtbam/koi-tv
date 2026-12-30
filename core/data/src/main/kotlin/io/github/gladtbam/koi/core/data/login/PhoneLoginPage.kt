package io.github.gladtbam.koi.core.data.login

import io.github.gladtbam.koi.core.data.lan.LanPage
import io.github.gladtbam.koi.core.data.lan.PageLanguage
import io.github.gladtbam.koi.core.model.ServerError

/**
 * 手机浏览器里看到的登录表单。没登录成功时地址和用户名留在表单里，密码要重新输入；自定义请求头的值也不放回网页里，
 * 但电视记着，`headerNames` 是记着的那些的名称。
 */
internal object PhoneLoginPage {

    fun form(
        lang: PageLanguage,
        address: String,
        headerNames: List<String>,
        username: String = "",
        message: String? = null,
    ): String = LanPage.html(
        lang,
        title(lang),
        """
        ${message?.let { "<p class=\"error\">${LanPage.escape(it)}</p>" }.orEmpty()}
        <p>${
            lang.pick(
                "The TV signs in as soon as you submit this form. Your password is only used to sign in and isn't saved.",
                "提交后电视会直接登录。密码只用来登录，不会保存。",
                "提交後電視會直接登入。密碼只用來登入，不會儲存。",
            )
        }</p>
        <form method="post" action="/login" autocomplete="off">
          <label>${lang.pick("Server address", "服务器地址", "伺服器位址")}
            <input type="text" name="address" value="${LanPage.escape(address)}" placeholder="192.168.1.10:8096"
              inputmode="url" autocapitalize="none" autocorrect="off" spellcheck="false" required></label>
          <label>${lang.pick("Username", "用户名", "使用者名稱")}
            <input type="text" name="username" value="${LanPage.escape(username)}"
              autocapitalize="none" autocorrect="off" spellcheck="false" required></label>
          <label>${lang.pick("Password", "密码", "密碼")}
            <input type="password" name="password"></label>
          ${headerFields(lang, headerNames)}
          <button type="submit">${lang.pick("Sign in", "登录", "登入")}</button>
        </form>
        <p><small>${
            lang.pick(
                "The connection between this device and the TV isn't encrypted. Only use this page on your own network.",
                "此设备与电视之间的连接没有加密，请只在自己的网络中使用此页面。",
                "此裝置與電視之間的連線沒有加密，請只在自己的網路中使用此頁面。",
            )
        }</small></p>
        """,
    )

    /** 大多数人用不到，平时收起来。 */
    private fun headerFields(lang: PageLanguage, names: List<String>): String = """
          <details${if (names.isEmpty()) "" else " open"}>
            <summary>${lang.pick("Custom request headers (optional)", "自定义请求头（可选）", "自訂請求標頭（選填）")}</summary>
            <p><small>${
        lang.pick(
            "For a reverse proxy that requires certain headers, such as a Cloudflare Access service token. Enter one per line, " +
                "as \"Name: value\". They're saved on the TV with the sign-in and sent only to this server, " +
                "over HTTPS unless the address starts with http://.",
            "服务器前面的反向代理要求特定请求头时填写，例如 Cloudflare Access 的服务令牌。每行一个，格式为“名称: 值”。" +
                "请求头会和登录信息一起保存在电视上，只发送给这台服务器；地址没有写明 http:// 时，只通过 HTTPS 连接。",
            "伺服器前面的反向代理要求特定請求標頭時填寫，例如 Cloudflare Access 的服務權杖。每行一個，格式為「名稱: 值」。" +
                "請求標頭會和登入資訊一起儲存在電視上，只傳送給這台伺服器；位址沒有寫明 http:// 時，只透過 HTTPS 連線。",
        )
    }</small></p>
            ${enteredHeaders(lang, names)}
            <textarea name="headers" rows="4" placeholder="CF-Access-Client-Id: …"
              aria-label="${lang.pick("Custom request headers", "自定义请求头", "自訂請求標頭")}"
              autocapitalize="none" autocorrect="off" spellcheck="false"></textarea>
          </details>"""

    private fun enteredHeaders(lang: PageLanguage, names: List<String>): String {
        if (names.isEmpty()) return ""
        val list = names.joinToString(lang.pick(", ", "、", "、"))
        val text = lang.pick(
            "Already entered: $list. If the server address is the same, leave this empty to keep them.",
            "已填写：$list。服务器地址不变时，留空则继续使用。",
            "已填寫：$list。伺服器位址不變時，留空則繼續使用。",
        )
        return "<p><small>${LanPage.escape(text)}</small></p>"
    }

    fun incomplete(lang: PageLanguage, address: String, headerNames: List<String>, username: String): String = form(
        lang,
        address,
        headerNames,
        username,
        lang.pick("Enter the server address and username.", "请填写服务器地址和用户名。", "請填寫伺服器位址和使用者名稱。"),
    )

    /** 第 [line] 行的请求头不能用。不照抄那一行：里面可能有值。 */
    fun wrongHeader(
        lang: PageLanguage,
        address: String,
        headerNames: List<String>,
        username: String,
        line: Int,
    ): String = form(
        lang,
        address,
        headerNames,
        username,
        lang.pick(
            "Custom header $line can't be used. Enter each one as \"Name: value\". Koi sets headers such as Host and " +
                "Range itself.",
            "第 $line 行的自定义请求头无法使用。请按“名称: 值”的格式填写；Host、Range 等由 Koi 自动设置，不能填写。",
            "第 $line 行的自訂請求標頭無法使用。請按「名稱: 值」的格式填寫；Host、Range 等由 Koi 自動設定，不能填寫。",
        ),
    )

    fun badRequest(lang: PageLanguage): String = LanPage.message(
        lang,
        title(lang),
        lang.pick("Sign in with the form on the page.", "请使用页面上的表单登录。", "請使用頁面上的表單登入。"),
    )

    fun busy(lang: PageLanguage): String = LanPage.message(
        lang,
        title(lang),
        lang.pick("The TV is already signing in. Check the TV.", "电视正在登录，请查看电视。", "電視正在登入，請查看電視。"),
    )

    fun result(
        lang: PageLanguage,
        address: String,
        headerNames: List<String>,
        username: String,
        result: PhoneLoginResult,
    ): String = when (result) {
        is PhoneLoginResult.SignedIn -> LanPage.html(
            lang,
            title(lang),
            "<p>" + LanPage.escape(
                lang.pick(
                    "The TV is signed in to ${result.serverName} as ${result.username}. You can close this page.",
                    "电视已用“${result.username}”登录 ${result.serverName}，可以关闭此页面。",
                    "電視已用「${result.username}」登入 ${result.serverName}，可以關閉此頁面。",
                ),
            ) + "</p>",
        )
        is PhoneLoginResult.Failed -> form(lang, address, headerNames, username, describe(lang, result.error))
        PhoneLoginResult.AskingCertificate -> form(
            lang,
            address,
            headerNames,
            username,
            lang.pick(
                "The server's HTTPS certificate can't be verified. Choose on the TV whether to trust it, " +
                    "then submit again.",
                "服务器的 HTTPS 证书无法验证。请在电视上选择是否信任，然后重新提交。",
                "伺服器的 HTTPS 憑證無法驗證。請在電視上選擇是否信任，然後重新提交。",
            ),
        )
        PhoneLoginResult.AskingAddress -> LanPage.message(
            lang,
            title(lang),
            lang.pick(
                "The TV already has this server, but not at this address. Confirm on the TV whether to add it.",
                "电视上已有这台服务器，但没有使用过此地址。请在电视上确认是否添加。",
                "電視上已有這台伺服器，但沒有使用過此位址。請在電視上確認是否新增。",
            ),
        )
        PhoneLoginResult.Closed -> LanPage.message(
            lang,
            title(lang),
            lang.pick(
                "The TV has left the sign-in page. Open it again on the TV.",
                "电视已离开登录页面，请在电视上重新打开。",
                "電視已離開登入頁面，請在電視上重新開啟。",
            ),
        )
    }

    private fun describe(lang: PageLanguage, error: ServerError): String = when (error) {
        ServerError.INVALID_ADDRESS -> lang.pick(
            "That address doesn't look right. Enter something like 192.168.1.10:8096.",
            "地址格式不正确，请输入类似 192.168.1.10:8096 的地址。",
            "位址格式不正確，請輸入類似 192.168.1.10:8096 的位址。",
        )
        ServerError.UNREACHABLE -> lang.pick(
            "The TV can't reach this address. Check the address and port, and make sure the server is running.",
            "电视无法连接此地址。请检查地址和端口，并确认服务器已启动。",
            "電視無法連線至此位址。請檢查位址和連接埠，並確認伺服器已啟動。",
        )
        ServerError.HOST_NOT_FOUND -> lang.pick(
            "Can't find this domain name. Check the address, and the TV's network and DNS settings.",
            "找不到这个域名。请检查地址，以及电视的网络和 DNS 设置。",
            "找不到這個網域名稱。請檢查位址，以及電視的網路和 DNS 設定。",
        )
        ServerError.CONNECTION_REFUSED -> lang.pick(
            "The server refused the connection. Make sure Jellyfin or Emby is running, and check the port.",
            "服务器拒绝了连接。请确认 Jellyfin 或 Emby 正在运行，并检查端口。",
            "伺服器拒絕了連線。請確認 Jellyfin 或 Emby 正在執行，並檢查連接埠。",
        )
        ServerError.NO_RESPONSE -> lang.pick(
            "The server didn't respond. Check the address, and make sure the server is turned on.",
            "服务器没有响应。请检查地址，并确认服务器已开机。",
            "伺服器沒有回應。請檢查位址，並確認伺服器已開機。",
        )
        ServerError.PROXY_FAILED -> lang.pick(
            "Can't connect to the server through the proxy. Check the proxy settings on the TV.",
            "无法通过代理连接服务器。请在电视上检查代理的设置。",
            "無法透過代理伺服器連線到伺服器。請在電視上檢查代理伺服器的設定。",
        )
        ServerError.SERVER_DOWN -> lang.pick(
            "The reverse proxy responded, but the server behind it didn't. Make sure Jellyfin or Emby is running.",
            "反向代理有响应，但后面的服务器没有。请确认 Jellyfin 或 Emby 正在运行。",
            "反向代理有回應，但後面的伺服器沒有。請確認 Jellyfin 或 Emby 正在執行。",
        )
        ServerError.SECURE_CONNECTION_FAILED -> lang.pick(
            "Secure connection failed: the server's HTTPS certificate can't be verified.",
            "安全连接失败：服务器的 HTTPS 证书无法验证。",
            "安全連線失敗：伺服器的 HTTPS 憑證無法驗證。",
        )
        ServerError.NOT_A_SERVER -> lang.pick(
            "No Jellyfin or Emby server found at this address.",
            "此地址上未找到 Jellyfin 或 Emby 服务器。",
            "此位址上未找到 Jellyfin 或 Emby 伺服器。",
        )
        ServerError.UNSUPPORTED_VERSION -> lang.pick(
            "The server version is too old. Update it and try again. Emby needs version 4.8 or later.",
            "服务器版本过旧，请升级后重试。Emby 需要 4.8 或更高版本。",
            "伺服器版本過舊，請升級後重試。Emby 需要 4.8 或更高版本。",
        )
        ServerError.INVALID_CREDENTIALS -> lang.pick("Wrong username or password.", "用户名或密码错误。", "使用者名稱或密碼錯誤。")
        ServerError.NOT_SAVED -> lang.pick(
            "The TV couldn't save the sign-in. Check its storage space and try again.",
            "电视保存登录信息失败，请检查电视的存储空间后重试。",
            "電視儲存登入資訊失敗，請檢查電視的儲存空間後重試。",
        )
        else -> lang.pick("Something went wrong. Try again later.", "发生未知错误，请稍后重试。", "發生未知錯誤，請稍後重試。")
    }

    private fun title(lang: PageLanguage): String = lang.pick("Sign in to Koi", "登录 Koi", "登入 Koi")
}
