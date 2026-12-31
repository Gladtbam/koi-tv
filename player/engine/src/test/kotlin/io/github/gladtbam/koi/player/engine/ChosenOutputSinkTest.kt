package io.github.gladtbam.koi.player.engine

import android.media.AudioTrack
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.audio.AudioSink
import java.lang.reflect.Proxy
import java.nio.ByteBuffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ChosenOutputSinkTest {
    private var refusals = 0

    /** 选了设备、还没有记过时为 true。 */
    private var refuses = true

    private fun format(mimeType: String) = Format.Builder().setSampleMimeType(mimeType).build()

    /** 输出抛 [thrown] 时播放器收到的。 */
    private fun <T : Exception> passed(thrown: T): T {
        val target = Proxy.newProxyInstance(
            AudioSink::class.java.classLoader,
            arrayOf(AudioSink::class.java),
        ) { _, method, _ ->
            if (method.name == "handleBuffer") throw thrown
            null
        } as AudioSink
        val sink = ChosenOutputSink(target) {
            refusals++
            refuses
        }
        return assertThrows(thrown.javaClass) { sink.handleBuffer(ByteBuffer.allocate(4), 0, 1) }
    }

    private fun failure(mimeType: String): AudioSink.InitializationException =
        passed(AudioSink.InitializationException("开不了", 0, format(mimeType), false, null))

    private fun writeFailure(mimeType: String, code: Int): AudioSink.WriteException =
        passed(AudioSink.WriteException(code, format(mimeType), false))

    @Test
    fun `直通的输出一写就作废时也一样，别的写不进去照常报错`() {
        assertTrue(writeFailure(MimeTypes.AUDIO_E_AC3, AudioTrack.ERROR_DEAD_OBJECT).isRecoverable)
        assertFalse(writeFailure(MimeTypes.AUDIO_E_AC3, AudioTrack.ERROR_BAD_VALUE).isRecoverable)
        assertFalse(writeFailure(MimeTypes.AUDIO_RAW, AudioTrack.ERROR_DEAD_OBJECT).isRecoverable)
        assertEquals(1, refusals)
    }

    @Test
    fun `直通开不了时记下来，让播放器改由 Koi 解码接着播`() {
        assertTrue(failure(MimeTypes.AUDIO_AC3).isRecoverable)
        assertEquals(1, refusals)
        refuses = false
        assertFalse("没选设备，或者已经记过：照常报错", failure(MimeTypes.AUDIO_AC3).isRecoverable)
    }

    @Test
    fun `解码后的声音也开不了时照常报错`() {
        assertFalse(failure(MimeTypes.AUDIO_RAW).isRecoverable)
        assertEquals(0, refusals)
    }
}
