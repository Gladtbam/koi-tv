package io.github.gladtbam.koi.core.model

/**
 * 可以在手机上填、再送到电视页面上的输入框。同一个局域网里的人都能打开那个网页，
 * 所以电视上已经填了什么不送过去；[shown] 的除外，它要接着改，也没有什么要保密的。
 */
enum class PhoneField(val shown: Boolean = false) {
    NAME,
    KEYWORDS(shown = true),
    DNS_ADDRESS,
    MIRROR_ADDRESS,
    MAC_ADDRESS,
    SERVER_ADDRESS,
    HEADER_NAME,
    HEADER_VALUE,
    PROXY_ADDRESS,
    PROXY_USER,
    PROXY_PASSWORD,
}
