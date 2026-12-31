package io.github.gladtbam.koi.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EncryptedDnsTest {
    @Test
    fun `整理填的地址，没写的协议和路径补上`() {
        val expected = "https://dns.example.com/dns-query"
        for (text in listOf(
            " dns.example.com ",
            "dns.example.com/",
            "HTTPS://DNS.example.com/dns-query",
            "https://dns.example.com/dns-query{?dns}",
        )) {
            assertEquals(text, expected, normalizeDnsAddress(text))
        }
        assertEquals("https://1.1.1.1/dns-query", normalizeDnsAddress("1.1.1.1"))
        assertEquals("https://[2606:4700::1111]/dns-query", normalizeDnsAddress("https://[2606:4700::1111]"))
        assertEquals(
            "https://dns.example.com:8443/ab12/q?key=1",
            normalizeDnsAddress("dns.example.com:8443/ab12/q?key=1"),
        )
    }

    @Test
    fun `不加密的、不是网址的都不要`() {
        for (text in listOf(
            "",
            " ",
            "https://",
            "http://192.168.1.2/dns-query",
            "tls://dns.example.com",
            "dns example",
            "https://a:b@dns.example.com/dns-query",
            "https://dns.example.com/#a",
            "dns.example.com:84430",
            "dns.example.com:0",
            "https://[fe80::1%25eth0]/dns-query",
        )) {
            assertNull(text, normalizeDnsAddress(text))
        }
    }
}
