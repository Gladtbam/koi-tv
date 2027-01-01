package io.github.gladtbam.koi.player.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DownloadSpeedTest {
    private var time = 10_000L
    private var filling = false
    private var speed = newSpeed()

    private fun newSpeed() = DownloadSpeed({ filling }) { time }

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
    fun `跳转以后还是以前量到的，不会因为每次只读一小段就没有了`() {
        speed.onWanted(true)
        download(10_000, bytes = 25_000)
        speed.onWanted(false)
        time += 2_000
        speed.restart()
        repeat(30) {
            speed.onWanted(true)
            time += 5
            speed.add(1_000_000)
            speed.onWanted(false)
            time += 2_000
            assertEquals(2_500_000.0, checkNotNull(speed.whileDownloading()).toDouble(), 50_000.0)
        }
        // 缓冲没满时跳转，也不会突然写成 0
        speed.onWanted(true)
        download(5_000, bytes = 25_000)
        speed.restart()
        time += 50
        assertEquals(2_500_000.0, checkNotNull(speed.whileDownloading()).toDouble(), 100_000.0)
    }

    /** 往存储空间里下载 [millis]，每 10 毫秒收到 [bytes]；播放器每 200 毫秒从那里读走 1 MB（40 Mbps 的影片）。 */
    private fun downloadToStorage(millis: Long, bytes: Int) {
        repeat((millis / 200).toInt()) {
            speed.onWanted(false)
            download(190, bytes)
            speed.onWanted(true)
            download(10, bytes)
        }
    }

    @Test
    fun `往存储空间里下载时，播放器一会儿要一会儿不要，速度照样量，网速变了也看得出来`() {
        filling = true
        speed.onWanted(true)
        download(4_000, bytes = 120_000)
        downloadToStorage(20_000, bytes = 120_000)
        assertEquals(12_000_000.0, checkNotNull(speed.whileDownloading()).toDouble(), 600_000.0)
        downloadToStorage(8_000, bytes = 70_000)
        assertEquals(7_000_000.0, checkNotNull(speed.whileDownloading()).toDouble(), 400_000.0)
        // 连接断了，播放器还在读存好的
        downloadToStorage(4_000, bytes = 0)
        assertEquals(0L, speed.whileDownloading())
        // 存满了，不再下载：写最近一次量到的
        downloadToStorage(4_000, bytes = 70_000)
        speed.onWanted(false)
        filling = false
        time += 60_000
        assertEquals(7_000_000.0, checkNotNull(speed.whileDownloading()).toDouble(), 400_000.0)
    }

    /** 缓冲满着，每 2 秒要 1 MB，一读就有。 */
    private fun topUp(times: Int) = repeat(times) {
        speed.onWanted(false)
        time += 2_000
        speed.onWanted(true)
        time += 5
        speed.add(1_000_000)
    }

    @Test
    fun `断了几秒又很快填满，以后还是断开之前的速度，不会一直写得很慢`() {
        for ((before, refill) in listOf(6_000L to 480L, 6_000L to 40L, 1_000L to 160L)) {
            speed = newSpeed()
            speed.onWanted(true)
            download(before, bytes = 125_000)
            time += 6_000
            assertEquals("断着的时候就是 0", 0L, speed.whileDownloading())
            download(refill, bytes = 125_000)
            topUp(200)
            assertEquals(12_500_000.0, checkNotNull(speed.whileDownloading()).toDouble(), 700_000.0)
        }
    }

    @Test
    fun `断开以后变慢了，填得久，写的是现在的`() {
        speed.onWanted(true)
        download(6_000, bytes = 125_000)
        time += 6_000
        download(10_000, bytes = 20_000)
        topUp(200)
        assertEquals(2_000_000.0, checkNotNull(speed.whileDownloading()).toDouble(), 100_000.0)
    }

    @Test
    fun `服务器过几秒才有回应，等的时间不算进去`() {
        speed.onWanted(true)
        time += 5_000
        download(2_000, bytes = 125_000)
        topUp(20)
        assertEquals(12_500_000.0, checkNotNull(speed.whileDownloading()).toDouble(), 700_000.0)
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
        filling = true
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
