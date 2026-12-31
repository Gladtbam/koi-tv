package io.github.gladtbam.koi.core.data

import android.content.Context
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import java.net.URI
import java.net.URISyntaxException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 用户自己填的加密 DNS（DoH）：电视用的 DNS 解析不到服务器的域名，或者给出错误的地址时用。只管 Koi 自己的连接，
 * 所有服务器、检查更新和下载都用它。Koi 不自带。
 */
interface EncryptedDns {
    /** 填好的地址；没填时为 null。 */
    val address: StateFlow<String?>

    /** [address] 要先用 [normalizeDnsAddress] 整理过；null 是不用。 */
    fun set(address: String?)
}

/** 打开 Koi 后的第一个请求就要用，所以同步读。 */
@Singleton
internal class PreferencesEncryptedDns @Inject constructor(@ApplicationContext context: Context) : EncryptedDns {
    private val prefs = context.getSharedPreferences("koi_dns", Context.MODE_PRIVATE)

    private val _address = MutableStateFlow(prefs.getString(KEY_ADDRESS, null))
    override val address: StateFlow<String?> = _address.asStateFlow()

    override fun set(address: String?) {
        prefs.edit { if (address == null) remove(KEY_ADDRESS) else putString(KEY_ADDRESS, address) }
        _address.value = address
    }

    private companion object {
        const val KEY_ADDRESS = "address"
    }
}

/**
 * 把填的 [text] 整理成加密 DNS 的地址：没写协议时当作 HTTPS，没写路径时用通行的 `/dns-query`，
 * 去掉有的说明里带着的 `{?dns}`。不是 HTTPS 的网址时返回 null。
 */
fun normalizeDnsAddress(text: String): String? {
    val trimmed = text.trim().removeSuffix("{?dns}")
    if (trimmed.isEmpty() || trimmed.any(Char::isWhitespace)) return null
    return try {
        val uri = URI(if ("://" in trimmed) trimmed else "https://$trimmed")
        val valid = uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrEmpty() &&
            uri.userInfo == null && uri.fragment == null && (uri.port == -1 || uri.port in 1..65535) && '%' !in uri.host
        if (!valid) return null
        val port = if (uri.port >= 0) ":${uri.port}" else ""
        val path = uri.rawPath.orEmpty().ifEmpty { "/" }.let { if (it == "/") "/dns-query" else it }
        val query = uri.rawQuery?.let { "?$it" }.orEmpty()
        "https://${uri.host.lowercase()}$port$path$query"
    } catch (_: URISyntaxException) {
        null
    }
}
