package io.github.gladtbam.koi.player.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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

    @Test
    fun `一开始读到的就是攒下的时，量到以前不写速度`() {
        speed.restart()
        speed.onWanted(false)
        time += 5_000
        speed.onWanted(true)
        time += 5
        speed.add(4_000_000)
        assertNull(speed.whileDownloading())
        download(1_000, bytes = 10_000)
        assertEquals(1_000_000.0, checkNotNull(speed.whileDownloading()).toDouble(), 50_000.0)
    }

    /** 每 10 毫秒收到 [bytes]，共 [millis] 毫秒。 */
    private fun download(millis: Long, bytes: Int = 100_000) {
        repeat((millis / 10).toInt()) {
            time += 10
            speed.add(bytes)
        }
    }

    @Test
    fun `缓冲满了以后每次读到的是停着时攒下的，不拿它算`() {
        speed.onWanted(true)
        download(10_000, bytes = 25_000)
        assertEquals(2_500_000.0, checkNotNull(speed.whileDownloading()).toDouble(), 50_000.0)
        // 每 2 秒要 1 MB，系统早就收好了，几毫秒就读完
        fun topUp() {
            speed.onWanted(false)
            time += 2_000
            speed.onWanted(true)
            repeat(4) {
                time += 1
                speed.add(250_000)
            }
        }
        repeat(300) {
            topUp()
            assertEquals(2_500_000.0, checkNotNull(speed.whileDownloading()).toDouble(), 50_000.0)
        }

        // 网速慢下来，缓冲填不满了：攒下的读完以后就是现在的速度
        download(4_000, bytes = 2_000)
        assertEquals(200_000.0, checkNotNull(speed.whileDownloading()).toDouble(), 20_000.0)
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
