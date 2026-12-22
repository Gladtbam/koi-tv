package io.github.gladtbam.koi.player.engine

import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkRecoveryTest {

    private var time = 0L
    private val recovery = NetworkRecovery { time }

    private fun lost(errorCount: Int) = recovery.retryDelay(defaultDelay = 5_000, connectionLost = true, errorCount = errorCount)

    @Test
    fun `还没播起来就连不上时，试几次就报错`() {
        recovery.onPlayerState(Player.STATE_BUFFERING, playWhenReady = true)
        assertEquals(5_000, lost(errorCount = 3))
        assertEquals(C.TIME_UNSET, lost(errorCount = 4))
        assertFalse(recovery.reconnecting.value)
    }

    @Test
    fun `播起来以后断网一直重试，停下来等满三分钟才放弃`() {
        recovery.onPlayerState(Player.STATE_READY, playWhenReady = true)
        // 还有缓冲可播时不计时
        time = 600_000
        assertEquals(5_000, lost(errorCount = 100))
        assertTrue(recovery.reconnecting.value)

        recovery.onPlayerState(Player.STATE_BUFFERING, playWhenReady = true)
        time += NetworkRecovery.GIVE_UP_MS - 1
        // 同一次等待里别的回调不重新计时
        recovery.onPlayerState(Player.STATE_BUFFERING, playWhenReady = true)
        assertEquals(5_000, lost(errorCount = 130))
        time += 1
        assertEquals(C.TIME_UNSET, lost(errorCount = 131))
        assertFalse(recovery.reconnecting.value)
    }

    @Test
    fun `用户暂停时不计时，重新连上后不再提示`() {
        recovery.onPlayerState(Player.STATE_READY, playWhenReady = true)
        recovery.onPlayerState(Player.STATE_BUFFERING, playWhenReady = true)
        recovery.onPlayerState(Player.STATE_BUFFERING, playWhenReady = false)
        time += NetworkRecovery.GIVE_UP_MS * 2
        assertEquals(5_000, lost(errorCount = 50))
        recovery.onConnected()
        assertFalse(recovery.reconnecting.value)
    }

    @Test
    fun `不是断网的错误和 Media3 默认的一样`() {
        recovery.onPlayerState(Player.STATE_READY, playWhenReady = true)
        assertEquals(1_000, recovery.retryDelay(1_000, connectionLost = false, errorCount = 2))
        assertEquals(C.TIME_UNSET, recovery.retryDelay(3_000, connectionLost = false, errorCount = 4))
        // 解析失败、文件不存在这些，默认就不该再试
        assertEquals(C.TIME_UNSET, recovery.retryDelay(C.TIME_UNSET, connectionLost = false, errorCount = 1))
        assertFalse(recovery.reconnecting.value)
    }

    @Test
    fun `连接失败、超时和服务器暂时不可用算断网`() {
        assertTrue(NetworkRecovery.isConnectionLost(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED, null))
        assertTrue(NetworkRecovery.isConnectionLost(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT, null))
        assertFalse(NetworkRecovery.isConnectionLost(PlaybackException.ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED, null))
        for (code in listOf(502, 503, 504, 522)) {
            assertTrue(NetworkRecovery.isConnectionLost(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, code))
        }
        for (code in listOf(401, 403, 404, 500)) {
            assertFalse(NetworkRecovery.isConnectionLost(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, code))
        }
    }
}
