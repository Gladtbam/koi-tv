package io.github.gladtbam.koi.core.data.login

import io.github.gladtbam.koi.core.data.lan.LanPage
import io.github.gladtbam.koi.core.data.lan.PageLanguage
import io.github.gladtbam.koi.core.model.ServerError

/** 手机浏览器里看到的登录表单。没登录成功时地址和用户名留在表单里，密码要重新输入。 */
internal object PhoneLoginPage {

    fun form(lang: PageLanguage, address: String, username: String = "", message: String? = null): String = LanPage.html(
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

    fun incomplete(lang: PageLanguage, address: String, username: String): String = form(
        lang,
        address,
        username,
        lang.pick("Enter the server address and username.", "请填写服务器地址和用户名。", "請填寫伺服器位址和使用者名稱。"),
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

    fun result(lang: PageLanguage, address: String, username: String, result: PhoneLoginResult): String = when (result) {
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
        is PhoneLoginResult.Failed -> form(lang, address, username, describe(lang, result.error))
        PhoneLoginResult.AskingCertificate -> form(
            lang,
            address,
            username,
            lang.pick(
                "The server's HTTPS certificate can't be verified. Choose on the TV whether to trust it, then submit again.",
                "服务器的 HTTPS 证书无法验证。请在电视上选择是否信任，然后重新提交。",
                "伺服器的 HTTPS 憑證無法驗證。請在電視上選擇是否信任，然後重新提交。",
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
