package io.github.gladtbam.koi.core.data.certificates

import android.annotation.SuppressLint
import android.net.http.X509TrustManagerExtensions
import androidx.annotation.Keep
import io.github.gladtbam.koi.core.model.ServerCertificate
import io.github.gladtbam.koi.core.model.ServerCertificates
import io.github.gladtbam.koi.core.model.ServerTls
import io.github.gladtbam.koi.core.model.Session
import java.net.Socket
import java.security.KeyStore
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLSession
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509ExtendedTrustManager
import javax.net.ssl.X509TrustManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/** 信任过的证书：键是“主机:端口”，值是证书的 SHA-256。握手时在网络线程上读，所以是同步的。 */
internal interface PinStore {
    fun get(endpoint: String): String?
    fun set(endpoint: String, sha256: String)
    fun remove(endpoint: String)
    fun endpoints(): Set<String>
}

/**
 * 在系统的验证之上加一条：系统不信任的证书，如果正是用户在这个主机和端口上确认过的那一张，也通过。
 *
 * 只认完全相同的一张证书，不认它的颁发者，也不影响别的地址，所以整个应用（包括连 GitHub 的下载）共用也安全。
 * 确认过的证书不再看有效期和主机名：自签名证书常常过期没人管，用 IP 连时也没有对应的名字。
 */
internal class PinnedCertificates(
    private val system: X509ExtendedTrustManager,
    private val systemHostnames: HostnameVerifier,
    private val pins: PinStore,
) : ServerCertificates,
    ServerTls {

    private val _rejected = MutableStateFlow(emptyMap<String, ServerCertificate>())
    override val rejected: StateFlow<Map<String, ServerCertificate>> = _rejected

    override val trustManager: X509TrustManager = PinningTrustManager()

    override val socketFactory: SSLSocketFactory =
        SSLContext.getInstance("TLS").apply { init(null, arrayOf(trustManager), null) }.socketFactory

    /** 每次建立连接都会问，在证书验证通过之后。 */
    override val hostnameVerifier = HostnameVerifier { hostname, session ->
        val leaf = session.leaf() ?: return@HostnameVerifier false
        val passed = systemHostnames.verify(hostname, session) || accept(session.endpoint, leaf)
        if (passed) _rejected.update { it - session.endpoint }
        passed
    }

    override fun rejectedAt(address: String): ServerCertificate? = certificateAt(address, rejected.value)

    override fun forgetRejected(address: String) {
        val target = Target.of(address) ?: return
        _rejected.update { all -> all.filterKeys { !target.covers(it) } }
    }

    override fun trust(certificate: ServerCertificate) {
        pins.set(certificate.endpoint, certificate.sha256)
        _rejected.update { it - certificate.endpoint }
    }

    /**
     * 应用启动时调用：[sessions] 里没有账号在用的地址不再信任。运行中退出账号、删掉地址时先不清：
     * 之前建好的连接还留着，那时清掉，再登录时可能不问就连上了，信任却没有存下来。
     */
    fun keepOnly(sessions: List<Session>) {
        val used = sessions.flatMap { it.server.allAddresses }.mapNotNull(Target::of)
        pins.endpoints().filter { endpoint -> used.none { it.covers(endpoint) } }.forEach(pins::remove)
    }

    /** 是不是在 [endpoint] 上确认过 [leaf]；不是就记下来，好让界面去问。 */
    private fun accept(endpoint: String, leaf: X509Certificate): Boolean {
        val sha256 = MessageDigest.getInstance("SHA-256").digest(leaf.encoded).joinToString("") { "%02x".format(it) }
        val pinned = pins.get(endpoint)
        if (pinned == sha256) return true
        val certificate = ServerCertificate(
            endpoint = endpoint,
            sha256 = sha256,
            subject = leaf.commonName(),
            validFromMillis = leaf.notBefore.time,
            validUntilMillis = leaf.notAfter.time,
            replacesTrusted = pinned != null,
        )
        _rejected.update { it + (endpoint to certificate) }
        return false
    }

    // 先由系统验证，只多放行用户确认过指纹的那一张，不会放过别的证书
    @SuppressLint("CustomX509TrustManager")
    private inner class PinningTrustManager : X509ExtendedTrustManager() {

        override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String, socket: Socket) =
            check(chain, (socket as? SSLSocket)?.handshakeSession) {
                system.checkServerTrusted(chain, authType, socket)
            }

        override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String, engine: SSLEngine) =
            check(chain, engine.handshakeSession) { system.checkServerTrusted(chain, authType, engine) }

        private fun check(chain: Array<X509Certificate>, session: SSLSession?, bySystem: () -> Unit) {
            try {
                bySystem()
            } catch (e: CertificateException) {
                if (session == null || !accept(session.endpoint, chain[0])) throw e
            }
        }

        // 不知道连的是哪里时，只看系统信不信任
        override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) =
            system.checkServerTrusted(chain, authType)

        /**
         * OkHttp 按名字找这个方法（经过 [X509TrustManagerExtensions]），找不到就在每次创建客户端时
         * 把系统的一百多个根证书全读一遍。
         */
        @Keep
        @Suppress("unused")
        fun checkServerTrusted(chain: Array<X509Certificate>, authType: String, host: String): List<X509Certificate> =
            X509TrustManagerExtensions(system).checkServerTrusted(chain, authType, host)

        override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) =
            system.checkClientTrusted(chain, authType)

        override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String, socket: Socket) =
            system.checkClientTrusted(chain, authType, socket)

        override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String, engine: SSLEngine) =
            system.checkClientTrusted(chain, authType, engine)

        override fun getAcceptedIssuers(): Array<X509Certificate> = system.acceptedIssuers
    }

    companion object {
        fun systemTrustManager(keyStore: KeyStore? = null): X509ExtendedTrustManager =
            TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(keyStore) }
                .trustManagers.filterIsInstance<X509ExtendedTrustManager>().first()
    }
}

/** Jellyfin 和 Emby 默认的 HTTPS 端口。 */
private const val DEFAULT_SERVER_PORT = 8920

private val SSLSession.endpoint: String get() = "${normalizeHost(peerHost.orEmpty())}:$peerPort"

private fun SSLSession.leaf(): X509Certificate? = try {
    peerCertificates.firstOrNull() as? X509Certificate
} catch (_: SSLPeerUnverifiedException) {
    null
}

private fun normalizeHost(host: String): String = host.removeSurrounding("[", "]").lowercase()

/** 使用者的 CN；没有时用整个名字。 */
private fun X509Certificate.commonName(): String {
    val name = subjectX500Principal.name
    return Regex("(?:^|,)CN=((?:\\\\.|[^,\\\\])+)").find(name)?.groupValues?.get(1)?.replace(Regex("\\\\(.)"), "$1")
        ?: name
}

/** 连 [address] 时没通过验证的那张证书，[rejected] 是 [ServerCertificates.rejected] 的值。 */
fun certificateAt(address: String, rejected: Map<String, ServerCertificate>): ServerCertificate? {
    val target = Target.of(address) ?: return null
    return rejected.values.filter { target.covers(it.endpoint) }
        // 443 上常常是路由器或 NAS 自己的管理页
        .maxByOrNull { it.endpoint.endsWith(":$DEFAULT_SERVER_PORT") }
}

/** 一个地址指的主机和端口。没写端口时 [port] 为 null，哪个端口都算。 */
private data class Target(val host: String, val port: Int?) {

    fun covers(endpoint: String): Boolean =
        if (port == null) endpoint.substringBeforeLast(':') == host else endpoint == "$host:$port"

    companion object {
        private val AUTHORITY = Regex("""(\[[^]]*]|[^:]+)(?::(\d+))?""")

        fun of(address: String): Target? {
            val authority = address.trim().substringAfter("://").substringBefore('/').substringAfterLast('@')
            val (host, port) = AUTHORITY.matchEntire(authority)?.destructured ?: return null
            return Target(normalizeHost(host), port.toIntOrNull())
        }
    }
}
