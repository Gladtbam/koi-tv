package io.github.gladtbam.koi.player.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadSpeedTest {
    private var time = 10_000L
    private val speed = DownloadSpeed { time }

    @Test
    fun `按最近几秒算下载速度`() {
        // 每 100 毫秒 100 KB，也就是每秒 1 MB
        repeat(60) {
            speed.add(100_000)
            time += 100
        }
        assertEquals(1_000_000.0, speed.bytesPerSecond().toDouble(), 100_000.0)
    }

    @Test
    fun `断了以后速度很快降到 0`() {
        speed.add(5_000_000)
        time += DownloadSpeed.WINDOW_MS + 250
        assertEquals(0L, speed.bytesPerSecond())
    }

    @Test
    fun `刚开始缓冲时不拿之前的算，也不会算出很大的数`() {
        speed.add(50_000_000)
        time += 500
        speed.restart()
        speed.add(100_000)
        time += 50
        assertEquals(0L, speed.bytesPerSecond())
        time += 450
        assertEquals(200_000L, speed.bytesPerSecond())
    }

    @Test
    fun `平均速度从这次开始缓冲算起`() {
        speed.add(50_000_000)
        time += 5_000
        speed.restart()
        speed.add(100_000)
        assertEquals(400_000L, speed.average())
        time += 20_000
        assertEquals(5_000L, speed.average())
    }

    /** 每 10 毫秒收到 [bytes]，共 [millis] 毫秒。 */
    private fun download(millis: Long, bytes: Int = 100_000) {
        repeat((millis / 10).toInt()) {
            time += 10
            speed.add(bytes)
        }
    }

    @Test
    fun `缓冲满了以后偶尔下载一小段，写的是下载时的速度`() {
        // 每 2 秒下载 100 毫秒，下载时每秒 10 MB
        repeat(5) {
            speed.onWanted(true)
            download(100)
            speed.onWanted(false)
            time += 1_900
        }
        assertEquals(10_000_000.0, checkNotNull(speed.whileDownloading()).toDouble(), 500_000.0)
        assertTrue("按整段时间平均的慢得多", speed.bytesPerSecond() < 1_000_000)
        time += DownloadSpeed.RECENT_MS
        assertNull("很久没有下载", speed.whileDownloading())
    }

    @Test
    fun `要数据却收不到时速度降下来`() {
        speed.onWanted(true)
        download(5_000, bytes = 10_000)
        assertEquals(1_000_000.0, checkNotNull(speed.whileDownloading()).toDouble(), 50_000.0)
        time += 1_500
        assertEquals(500_000.0, checkNotNull(speed.whileDownloading()).toDouble(), 100_000.0)
        time += 2_000
        assertEquals(0L, speed.whileDownloading())
    }

    @Test
    fun `内存满了还往存储空间里下载的也算`() {
        speed.onWanted(true)
        download(1_000, bytes = 10_000)
        speed.onWanted(false)
        download(4_000, bytes = 20_000)
        assertEquals(2_000_000.0, checkNotNull(speed.whileDownloading()).toDouble(), 100_000.0)
    }

    @Test
    fun `还没有下载时不写速度`() {
        assertNull(speed.whileDownloading())
        speed.onWanted(true)
        time += 1_000
        assertEquals(0L, speed.whileDownloading())
    }
}
