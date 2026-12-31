package io.github.gladtbam.koi.player.engine

import io.github.gladtbam.koi.core.model.Connections
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThisDeviceTest {

    @Test
    fun `指向这台设备自己的地址，怎么写都认得出`() {
        for (host in listOf(
            "localhost", "127.0.0.1", "127.9.9.9", "0.0.0.0", "[::1]", "[0:0:0:0:0:0:0:1]", "[::]", "[::ffff:7f00:1]",
            "[::ffff:127.0.0.1]",
        )) {
            assertTrue(host, pointsToThisDevice(host, Connections.System::lookup))
        }
    }

    @Test
    fun `局域网和外面的地址不算`() {
        for (host in listOf("192.168.1.5", "10.0.2.2", "8.8.8.8", "[fe80::1]", "[2001:db8::1]")) {
            assertFalse(host, pointsToThisDevice(host, Connections.System::lookup))
        }
    }
}
