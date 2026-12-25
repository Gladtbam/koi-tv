package io.github.gladtbam.koi.core.data.dlna

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class CastRendererTest {
    private var now = 1_000L
    private val renderer = CastRenderer { now }

    private val first = CastMedia("http://a/1.mp4")
    private val second = CastMedia("http://a/2.mp4", durationMillis = 50_000)

    private val state get() = renderer.status.value.state
    private val target get() = renderer.target.value

    /** 播放页照着 [CastRenderer.target] 做完后的报告。 */
    private fun report(position: Long = 0, buffering: Boolean = false, duration: Long? = 100_000) {
        val target = target!!
        renderer.report(target.castId, target.revision, CastPlayback(target.playing, buffering, position, duration))
    }

    private fun assertFails(code: Int, action: () -> Unit) {
        try {
            action()
        } catch (e: UpnpException) {
            assertEquals(code, e.code)
            return
        }
        fail("应该报错 $code")
    }

    private fun playing(media: CastMedia = first) {
        renderer.setMedia(media)
        renderer.play()
        report()
        assertEquals(TransportState.PLAYING, state)
    }

    @Test
    fun `没有视频时不能播放、暂停、跳转，停止不算错`() {
        assertFails(701) { renderer.play() }
        assertFails(701) { renderer.pause() }
        assertFails(701) { renderer.seek(1) }
        assertFails(701) { renderer.setNext(first) }
        renderer.stop()
        assertEquals(TransportState.NO_MEDIA_PRESENT, state)
    }

    @Test
    fun `给了地址等手机按播放，打开后才算在播放`() {
        renderer.setMedia(first)
        assertEquals(TransportState.STOPPED, state)
        assertNull(target)
        renderer.play()
        assertEquals(TransportState.TRANSITIONING, state)
        assertSame(first, target?.media)
        assertTrue(target!!.playing)
        assertNull(target!!.seek)
        report(buffering = true)
        assertEquals(TransportState.TRANSITIONING, state)
        report()
        assertEquals(TransportState.PLAYING, state)
        assertEquals(100_000, renderer.status.value.durationMillis)
    }

    @Test
    fun `正在播放时位置跟着时间走，不超过时长`() {
        playing()
        now += 5_000
        assertEquals(5_000, renderer.positionMillis())
        report(position = 4_800, buffering = true)
        now += 5_000
        assertEquals(4_800, renderer.positionMillis())
        report(position = 4_900)
        now += 500_000
        assertEquals(100_000, renderer.positionMillis())
    }

    @Test
    fun `指令马上反映到状态上，晚到的旧报告不算`() {
        playing()
        now += 3_000
        val before = target!!
        renderer.pause()
        assertEquals(TransportState.PAUSED_PLAYBACK, state)
        assertEquals(3_000, renderer.positionMillis())
        // 播放页还没处理暂停
        renderer.report(before.castId, before.revision, CastPlayback(true, false, 3_100, 100_000))
        assertEquals(TransportState.PAUSED_PLAYBACK, state)
        assertFalse(target!!.playing)
        now += 10_000
        assertEquals(3_000, renderer.positionMillis())
        renderer.play()
        assertEquals(TransportState.PLAYING, state)
        now += 1_000
        assertEquals(4_000, renderer.positionMillis())
    }

    @Test
    fun `用遥控器暂停，手机上看得到，还能再按播放`() {
        playing()
        val target = target!!
        renderer.report(target.castId, target.revision, CastPlayback(false, false, 8_000, 100_000))
        assertEquals(TransportState.PAUSED_PLAYBACK, state)
        assertEquals(8_000, renderer.positionMillis())
        renderer.play()
        assertTrue(this.target!!.playing)
        assertNotEquals(target.revision, this.target!!.revision)
    }

    @Test
    fun `还没打开就暂停、跳转，播放页打开后照最后的样子来`() {
        renderer.setMedia(first)
        renderer.play()
        renderer.seek(30_000)
        renderer.pause()
        assertEquals(30_000L, target?.seek?.positionMillis)
        assertFalse(target!!.playing)
        assertEquals(TransportState.PAUSED_PLAYBACK, state)
        renderer.play()
        assertEquals(TransportState.TRANSITIONING, state)
        assertEquals(30_000, renderer.positionMillis())
    }

    @Test
    fun `停着时先跳转，播放时从那里开始，只用一次`() {
        renderer.setMedia(first)
        renderer.seek(20_000)
        assertEquals(20_000, renderer.positionMillis())
        renderer.play()
        assertEquals(20_000L, target?.seek?.positionMillis)
        renderer.stop()
        renderer.play()
        assertNull(target?.seek)
    }

    @Test
    fun `连着跳两次一样的位置也算两次，超出时长的停在结尾`() {
        playing()
        renderer.seek(500_000)
        val seek = target!!.seek!!
        assertEquals(100_000, seek.positionMillis)
        renderer.seek(500_000)
        assertNotEquals(seek.id, target!!.seek!!.id)
    }

    @Test
    fun `播放中换视频马上换过去，同一个地址接着播`() {
        playing()
        val castId = target!!.castId
        renderer.setMedia(CastMedia(first.url, title = "标题"))
        assertEquals(castId, target!!.castId)
        assertEquals("标题", target!!.media.title)
        assertEquals(TransportState.PLAYING, state)

        renderer.setMedia(second)
        assertNotEquals(castId, target!!.castId)
        assertEquals(TransportState.TRANSITIONING, state)
        assertEquals(50_000, renderer.status.value.durationMillis)
        assertEquals(0, renderer.positionMillis())
        // 上一个视频的报告不算
        renderer.report(castId, 99, CastPlayback(true, false, 7_000, 100_000))
        renderer.ended(castId)
        renderer.failed(castId)
        renderer.left(castId)
        assertEquals(TransportState.TRANSITIONING, state)
        assertEquals(0, renderer.positionMillis())
    }

    @Test
    fun `播完后停下，位置留在结尾`() {
        playing()
        now += 99_000
        renderer.ended(target!!.castId)
        assertEquals(TransportState.STOPPED, state)
        assertNull(target)
        assertEquals(100_000, renderer.positionMillis())
        renderer.play()
        assertEquals(0, renderer.positionMillis())
    }

    @Test
    fun `给过下一个时接着播`() {
        playing()
        renderer.setNext(second)
        renderer.ended(target!!.castId)
        assertSame(second, target?.media)
        assertNull(renderer.status.value.next)
        assertEquals(TransportState.TRANSITIONING, state)
        report()
        assertFails(711) { renderer.next() }
        renderer.setNext(first)
        renderer.pause()
        renderer.next()
        assertSame(first, target?.media)
        assertFalse(target!!.playing)
    }

    @Test
    fun `出错时告诉手机，再试时从出错的地方接着来`() {
        playing()
        now += 40_000
        renderer.failed(target!!.castId)
        assertEquals(TransportState.STOPPED, state)
        assertTrue(renderer.status.value.failed)
        renderer.play()
        assertFalse(renderer.status.value.failed)
        assertEquals(40_000L, target?.seek?.positionMillis)
    }

    @Test
    fun `用户离开播放页后停下，留着位置`() {
        playing()
        now += 6_000
        renderer.left(target!!.castId)
        assertEquals(TransportState.STOPPED, state)
        assertEquals(6_000, renderer.positionMillis())
        renderer.clear()
        assertEquals(TransportState.NO_MEDIA_PRESENT, state)
        assertEquals(0, renderer.positionMillis())
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `停下一阵子后忘掉放过什么，又开始播时不忘`() = runTest {
        backgroundScope.launch { renderer.forgetWhenIdle(flowOf(false)) }
        playing()
        advanceTimeBy(CastRenderer.FORGET_AFTER_MS * 2)
        assertEquals(TransportState.PLAYING, state)
        renderer.stop()
        advanceTimeBy(CastRenderer.FORGET_AFTER_MS - 1)
        renderer.play()
        advanceTimeBy(CastRenderer.FORGET_AFTER_MS * 2)
        assertNotNull(target)
        renderer.stop()
        advanceTimeBy(CastRenderer.FORGET_AFTER_MS + 1)
        assertNull(renderer.status.value.media)
        assertEquals(TransportState.NO_MEDIA_PRESENT, state)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `停在出错页时一直能重试，关掉以后才开始算`() = runTest {
        val screenOpen = MutableStateFlow(true)
        backgroundScope.launch { renderer.forgetWhenIdle(screenOpen) }
        playing()
        renderer.failed(target!!.castId)
        advanceTimeBy(CastRenderer.FORGET_AFTER_MS * 3)
        renderer.play()
        assertNotNull(target)
        renderer.failed(target!!.castId)
        screenOpen.value = false
        advanceTimeBy(CastRenderer.FORGET_AFTER_MS + 1)
        assertNull(renderer.status.value.media)
    }
}
