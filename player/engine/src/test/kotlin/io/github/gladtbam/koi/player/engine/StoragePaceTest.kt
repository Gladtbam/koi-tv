package io.github.gladtbam.koi.player.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StoragePaceTest {

    private val pace = StoragePace()

    /** 收写 [megabytes]，网络和写入每秒各能走多少 MB。 */
    private fun run(megabytes: Int, network: Double, storage: Double) = repeat(megabytes * 16) {
        val chunk = 64 * 1024
        fun nanos(speed: Double) = (chunk / (speed * 1024 * 1024) * 1e9).toLong()
        pace.add(chunk, nanos(network), nanos(storage))
    }

    @Test
    fun `写得慢又比网络慢才算`() {
        run(4, network = 100.0, storage = 10.0)
        assertTrue(pace.storageIsSlow)
    }

    @Test
    fun `网络更慢时不怪存储空间`() {
        run(8, network = 5.0, storage = 10.0)
        assertFalse(pace.storageIsSlow)
    }

    @Test
    fun `本来就写得很快时，网络再快也不算`() {
        run(8, network = 500.0, storage = 60.0)
        assertFalse(pace.storageIsSlow)
    }

    @Test
    fun `刚开始几 MB 不下结论`() {
        run(3, network = 100.0, storage = 1.0)
        assertFalse(pace.storageIsSlow)
    }

    @Test
    fun `开始很快、写多了慢下来的也看得出来`() {
        run(64, network = 50.0, storage = 200.0)
        assertFalse(pace.storageIsSlow)
        run(16, network = 50.0, storage = 8.0)
        assertTrue(pace.storageIsSlow)
    }
}
