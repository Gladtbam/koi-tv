package io.github.gladtbam.koi.player.engine

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.test.core.app.ApplicationProvider
import java.io.InterruptedIOException
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** 缓冲文件还在准备（等上一个视频的文件关好）时，结束播放、跳走了怎么办。 */
@OptIn(UnstableApi::class)
class StorageBufferingDeviceTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val directory = StorageBuffering.internalDirectory(context)
    private val spec = DataSpec(Uri.parse("http://127.0.0.1/stream"))

    /** 准备时不该连服务器。 */
    private val network = DataSource.Factory { throw AssertionError("连了服务器") }
    private val threads = Executors.newCachedThreadPool()
    private val closing = LinkedBlockingQueue<Runnable>()
    private val buffering = StorageBuffering(context, volumeId = null, neededBytesPerSecond = null)

    /** 上一个视频的文件还没关好，新的要等它。 */
    @Before
    fun leaveOldFile() {
        BufferStorage(directory, slots = 2, slotBytes = 1_000) { Long.MAX_VALUE }.closeOn(closing::add)
    }

    @After
    fun finish() {
        closing.poll()?.run()
        buffering.close()
        threads.shutdownNow()
    }

    @Test
    fun 准备好以前播放就结束了_不留下文件也不再用() {
        val opening = threads.submit(Callable { buffering.bufferFor(spec, network) })
        Thread.sleep(200)
        // 主线程来问、来结束都不用等
        assertEquals(0, buffering.millisAhead(1_000))
        buffering.close()
        assertTrue("没有等旧文件", !opening.isDone)
        closing.take().run()

        assertNull(opening.get(5, TimeUnit.SECONDS))
        assertNull(buffering.bufferFor(spec, network))
        TemporaryFiles.makeRoom(directory)
        assertEquals(emptyList<String>(), directory.list().orEmpty().toList())
    }

    @Test
    fun 准备的时候跳走了_下次打开时再准备() {
        var error: Throwable? = null
        val opening = Thread { error = runCatching { buffering.bufferFor(spec, network) }.exceptionOrNull() }
        opening.start()
        Thread.sleep(200)
        opening.interrupt()
        opening.join(2_000)
        assertTrue("中断后得到的是 $error", error is InterruptedIOException)

        closing.take().run()
        assertNotNull(buffering.bufferFor(spec, network))
    }
}
