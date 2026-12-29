package io.github.gladtbam.koi.core.data.certificates

import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.Socket
import java.security.KeyStore
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.ClassRule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** 用真的 TLS 握手测：两张自签名证书，本机上开服务器。 */
class PinnedCertificatesTest {

    private class MemoryPins(val pins: MutableMap<String, String> = mutableMapOf()) : PinStore {
        override fun get(endpoint: String) = pins[endpoint]
        override fun set(endpoint: String, sha256: String) = pins.set(endpoint, sha256)
        override fun remove(endpoint: String) {
            pins -= endpoint
        }
        override fun endpoints() = pins.keys.toSet()
    }

    private val servers = mutableListOf<SSLServerSocket>()
    private val pins = MemoryPins()
    private val strict = HostnameVerifier { _, _ -> false }

    private fun certificates(trusted: KeyStore? = null, hostnames: HostnameVerifier = strict) =
        PinnedCertificates(PinnedCertificates.systemTrustManager(trusted), hostnames, pins)

    @After
    fun close() = servers.forEach { it.close() }

    /** 开一台用 [identity] 的服务器，返回端口。 */
    private fun serve(identity: KeyStore, port: Int = 0): Int {
        val keys =
            KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(identity, PASSWORD) }
        val context = SSLContext.getInstance("TLS").apply { init(keys.keyManagers, null, null) }
        val server = context.serverSocketFactory
            .createServerSocket(port, 5, InetAddress.getLoopbackAddress()) as SSLServerSocket
        servers += server
        thread(isDaemon = true) {
            while (!server.isClosed) {
                try {
                    server.accept().use { it.getOutputStream().write(1) }
                } catch (_: IOException) {
                    // 客户端不信任证书时断开，或者测试结束
                }
            }
        }
        return server.localPort
    }

    /** 和 HTTP 客户端一样：先连 TCP，再握手，最后核对主机名。 */
    private fun PinnedCertificates.connect(port: Int, host: String = "localhost") {
        val raw = Socket(InetAddress.getLoopbackAddress(), port)
        (socketFactory.createSocket(raw, host, port, true) as SSLSocket).use { socket ->
            socket.startHandshake()
            if (!hostnameVerifier.verify(host, socket.session)) throw SSLPeerUnverifiedException(host)
            assertEquals(1, socket.inputStream.read())
        }
    }

    @Test
    fun `自签名证书先拒绝，确认之后才能连`() {
        val port = serve(first)
        val certificates = certificates()

        assertThrows(SSLHandshakeException::class.java) { certificates.connect(port) }
        val asked = checkNotNull(certificates.rejectedAt("https://localhost:$port/jellyfin"))
        assertEquals("localhost:$port", asked.endpoint)
        assertEquals(sha256(first), asked.sha256)
        assertEquals("NAS, 客厅", asked.subject)
        assertFalse(asked.replacesTrusted)

        certificates.trust(asked)
        certificates.connect(port)
        assertNull(certificates.rejectedAt("localhost"))
        // 重新打开应用后还记得
        certificates().connect(port)
    }

    @Test
    fun `换了证书时重新拒绝，并说明以前信任过另一张`() {
        val port = serve(second)
        pins.set("localhost:$port", sha256(first))
        val certificates = certificates()
        assertThrows(SSLHandshakeException::class.java) { certificates.connect(port) }
        assertTrue(checkNotNull(certificates.rejectedAt("localhost:$port")).replacesTrusted)
    }

    @Test
    fun `只在确认过的主机和端口上信任`() {
        val port = serve(first)
        val other = serve(first)
        pins.set("localhost:$port", sha256(first))
        val certificates = certificates()
        certificates.connect(port)
        assertThrows(SSLHandshakeException::class.java) { certificates.connect(other) }
        assertThrows(SSLHandshakeException::class.java) { certificates.connect(port, host = "github.com") }
    }

    @Test
    fun `系统信任的证书照常连，主机名不对时也要确认`() {
        val port = serve(first)
        certificates(trusted = first, hostnames = { _, _ -> true }).connect(port)

        val certificates = certificates(trusted = first)
        assertThrows(SSLPeerUnverifiedException::class.java) { certificates.connect(port) }
        certificates.trust(checkNotNull(certificates.rejectedAt("localhost")))
        certificates.connect(port)
    }

    @Test
    fun `按输入的地址找证书，没写端口时优先服务器默认的端口`() {
        val certificates = certificates()
        val port = serve(first)
        assertThrows(SSLHandshakeException::class.java) { certificates.connect(port, host = "NAS.local") }
        val rejected = certificates.rejected.value.values.single()
        assertEquals("nas.local:$port", rejected.endpoint)
        assertEquals(rejected, certificates.rejectedAt(" http://nas.LOCAL "))
        assertNull(certificates.rejectedAt("nas.local:1"))
        assertNull(certificates.rejectedAt("other.local"))

        val router = rejected.copy(endpoint = "nas.local:443")
        val server = rejected.copy(endpoint = "nas.local:8920")
        val all = listOf(router, server, rejected.copy(endpoint = "fd00::1:8920")).associateBy { it.endpoint }
        assertEquals(server, certificateAt("nas.local", all))
        assertEquals(router, certificateAt("https://nas.local:443", all))
        assertEquals("fd00::1:8920", certificateAt("https://[FD00::1]:8920/", all)?.endpoint)
        assertNull(certificateAt("not an address: x", all))

        certificates.forgetRejected("nas.local")
        assertNull(certificates.rejectedAt("nas.local"))
    }

    @Test
    fun `启动时去掉没有账号在用的地址`() {
        pins.pins += mapOf(
            "nas.local:8920" to "a",
            "home.example.com:443" to "b",
            "nas.local:443" to "c",
            "old.local:443" to "d",
        )
        // 没写端口的地址也可能连到默认端口上，都留着
        certificates().keepOnly(listOf(session("https://nas.local:8920"), session("https://home.example.com/jellyfin")))
        assertEquals(setOf("nas.local:8920", "home.example.com:443"), pins.endpoints())
    }

    private fun session(url: String) =
        Session(ServerInfo(url, "NAS", "12.0.0", ServerType.JELLYFIN, url), "user", "小明", "token")

    private companion object {
        val PASSWORD = "changeit".toCharArray()

        @ClassRule
        @JvmField
        val tmp = TemporaryFolder()

        val first by lazy { selfSigned("first", "CN=NAS\\, 客厅, O=Home") }
        val second by lazy { selfSigned("second", "CN=NAS 2") }

        fun sha256(store: KeyStore): String = MessageDigest.getInstance("SHA-256")
            .digest(store.getCertificate(store.aliases().nextElement()).encoded).joinToString("") { "%02x".format(it) }

        /** JDK 没有公开的接口能生成证书，用它自带的 keytool。 */
        fun selfSigned(name: String, subject: String): KeyStore {
            val file = File(tmp.root, "$name.p12")
            val process = ProcessBuilder(
                File(System.getProperty("java.home"), "bin/keytool").path,
                "-J-Dsun.jnu.encoding=UTF-8", "-J-Dfile.encoding=UTF-8",
                "-genkeypair", "-alias", name, "-dname", subject, "-keyalg", "EC", "-groupname", "secp256r1",
                "-validity", "30",
                "-storetype", "PKCS12", "-keystore", file.path, "-storepass", String(PASSWORD),
            ).redirectErrorStream(true).start()
            val output = process.inputStream.bufferedReader().readText()
            check(process.waitFor(30, TimeUnit.SECONDS) && process.exitValue() == 0) { output }
            return KeyStore.getInstance("PKCS12").apply { file.inputStream().use { load(it, PASSWORD) } }
        }
    }
}
