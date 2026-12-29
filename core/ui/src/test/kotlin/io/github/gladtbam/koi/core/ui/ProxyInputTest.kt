package io.github.gladtbam.koi.core.ui

import io.github.gladtbam.koi.core.model.ProxyType
import io.github.gladtbam.koi.core.model.ServerProxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProxyInputTest {

    private val saved = ServerProxy(ProxyType.SOCKS5, "192.168.1.2", 1080, "koi", "old")

    private fun input(address: String, user: String = "", password: String = "") =
        ProxyInput(ProxyType.SOCKS5, address, user, password)

    @Test
    fun `没填密码、主机和用户名没变时沿用原来的密码`() {
        assertEquals(saved.copy(port = 1081), input("192.168.1.2:1081", "koi").toProxy(saved))
        assertEquals("", input("192.168.1.3:1080", "koi").toProxy(saved)?.password)
        assertEquals("", input("192.168.1.2:1080", "someone").toProxy(saved)?.password)
        assertEquals("new", input("192.168.1.2:1080", "koi", "new").toProxy(saved)?.password)
        assertNull(input("192.168.1.2").toProxy(saved))
    }

    @Test
    fun `粘贴带登录信息的整条地址时，用户名没动过就用粘贴的`() {
        val pasted = "socks5://someone:new@192.168.1.2:1080"
        assertEquals(saved.copy(user = "someone", password = "new"), input(pasted, "koi").toProxy(saved))
        assertEquals(saved.copy(user = "someone", password = "new"), input(pasted).toProxy(null))
        assertEquals(saved.copy(password = "typed"), input(pasted, "koi", "typed").toProxy(saved))
        assertEquals(saved, input("socks5://koi@192.168.1.2:1080", "koi").toProxy(saved))
    }
}
