package io.github.gladtbam.koi.core.data.lan

import java.io.ByteArrayInputStream
import java.io.InputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 手机发来的表单：局域网里谁都能连，慢慢地发不能一直占着连接。 */
class LanServerBodyTest {

    private val sent = "code=123456".toByteArray()
    private var now = 0L

    /** 一次给一个字节，每个字节隔 [nanos]。 */
    private fun slowly(nanos: Long): InputStream = object : ByteArrayInputStream(sent) {
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            now += nanos
            return super.read(b, off, 1)
        }
    }

    @Test
    fun `分成几次发来的也收得全`() {
        assertArrayEquals(sent, LanServer.readBody(slowly(1_000_000_000), sent.size) { now })
    }

    @Test
    fun `一直慢慢地发，到时间就不等了`() {
        assertNull(LanServer.readBody(slowly(5_000_000_000), sent.size) { now })
        assertTrue("等了 ${now / 1_000_000_000} 秒", now <= LanServer.BODY_NANOS + 5_000_000_000)
    }

    @Test
    fun `没发完就断开的不算`() {
        assertNull(LanServer.readBody(ByteArrayInputStream(sent), sent.size + 1) { now })
    }
}
