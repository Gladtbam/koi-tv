package io.github.gladtbam.koi.core.model

/** 可以在手机上填、再送到电视页面上的输入框。[secret] 的等同于密码，已经填了什么不送到手机上。 */
enum class PhoneField(val secret: Boolean = false) {
    NAME,
    KEYWORDS,
    DNS_ADDRESS,
    MIRROR_ADDRESS,
    MAC_ADDRESS,
    SERVER_ADDRESS,
    HEADER_NAME,
    HEADER_VALUE(secret = true),

    /** 可能粘贴了带密码的整条地址。 */
    PROXY_ADDRESS(secret = true),
    PROXY_USER,
    PROXY_PASSWORD(secret = true),
}
