package io.github.gladtbam.koi.server.common

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class UdpWakeOnLanTest {

    @Test
    fun `发出的内容是 6 个 FF 和重复 16 遍的 MAC 地址`() = runBlocking {
        val loopback = InetAddress.getLoopbackAddress()
        DatagramSocket(0, loopback).use { receiver ->
            receiver.soTimeout = 5_000
            UdpWakeOnLan({ listOf(loopback) }, receiver.localPort).send("00:11:32:AA:BB:CC")
            val packet = DatagramPacket(ByteArray(200), 200)
            receiver.receive(packet)

            val data = packet.data.copyOf(packet.length)
            assertEquals(102, data.size)
            assertArrayEquals(ByteArray(6) { -1 }, data.copyOf(6))
            val mac = byteArrayOf(0x00, 0x11, 0x32, 0xAA.toByte(), 0xBB.toByte(), 0xCC.toByte())
            for (n in 0 until 16) assertArrayEquals(mac, data.copyOfRange(6 + n * 6, 12 + n * 6))
        }
    }
}
