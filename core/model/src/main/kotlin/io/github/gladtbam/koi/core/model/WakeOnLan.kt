package io.github.gladtbam.koi.core.model

/** 网络唤醒（Wake-on-LAN）：在局域网里广播，唤醒网卡是这个 MAC 地址的设备。没有回应，不知道有没有醒。 */
fun interface WakeOnLan {
    /** [macAddress] 是 [normalizeMacAddress] 的结果。 */
    suspend fun send(macAddress: String)
}

/**
 * 用户填的 MAC 地址统一写成 `00:11:32:AA:BB:CC`：分隔用冒号、横线、点、空格或者不分隔都认得，不分大小写。
 * 不是一块网卡的地址（位数不对、全是 0、组播和广播地址）时返回 null。
 */
fun normalizeMacAddress(text: String): String? {
    val digits = text.filterNot { it.isWhitespace() || it in ":：-." }.uppercase()
    if (digits.length != MAC_DIGITS || digits.any { it !in '0'..'9' && it !in 'A'..'F' }) return null
    val isGroup = digits.take(2).toInt(HEX) and 1 != 0
    if (isGroup || digits.all { it == '0' }) return null
    return digits.chunked(2).joinToString(":")
}

private const val MAC_DIGITS = 12
private const val HEX = 16
