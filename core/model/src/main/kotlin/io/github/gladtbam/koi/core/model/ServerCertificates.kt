package io.github.gladtbam.koi.core.model

import javax.net.ssl.HostnameVerifier
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.X509TrustManager
import kotlinx.coroutines.flow.StateFlow

/**
 * 连服务器的 HTTP 客户端都用这一套来验证 HTTPS 证书：系统信任的照常通过，系统不信任的，只有用户在
 * 这个地址上确认过的那一张能通过，见 [ServerCertificates]。
 */
interface ServerTls {
    val socketFactory: SSLSocketFactory
    val trustManager: X509TrustManager
    val hostnameVerifier: HostnameVerifier
}

/** 电视验证不了的服务器证书：多半是自签名的，也可能过期了，或者不是发给这个地址的。 */
data class ServerCertificate(
    /** 出示证书的地址，“主机:端口”。 */
    val endpoint: String,
    /** 整张证书的 SHA-256，小写十六进制。 */
    val sha256: String,
    /** 证书上写的使用者，没写时为空。 */
    val subject: String,
    val validFromMillis: Long,
    val validUntilMillis: Long,
    /** 用户在这个地址上信任过另一张证书，现在换成了这张。 */
    val replacesTrusted: Boolean,
)

/** 用户确认过的服务器证书。一次只信任一个地址上的一张，换了证书要重新确认。 */
interface ServerCertificates {

    /** 没通过验证的证书，键是 [ServerCertificate.endpoint]。那个地址再连一次通过后去掉。 */
    val rejected: StateFlow<Map<String, ServerCertificate>>

    /** 连 [address]（用户输入的，可以省略协议和端口）时没通过验证的证书。 */
    fun rejectedAt(address: String): ServerCertificate?

    /** 忘掉以前连 [address] 时没通过的证书，之后 [rejectedAt] 只有新的。 */
    fun forgetRejected(address: String)

    fun trust(certificate: ServerCertificate)
}
