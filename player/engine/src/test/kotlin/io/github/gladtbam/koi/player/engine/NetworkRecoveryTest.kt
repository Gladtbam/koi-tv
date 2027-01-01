package io.github.gladtbam.koi.player.engine

import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import io.github.gladtbam.koi.player.engine.NetworkRecovery.Trouble
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkRecoveryTest {

    private var time = 0L
    private val recovery = NetworkRecovery { time }

    private fun lost(errorCount: Int) =
        recovery.retryDelay(defaultDelay = 5_000, trouble = Trouble.DISCONNECTED, errorCount = errorCount)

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
        assertEquals(1_000, recovery.retryDelay(1_000, trouble = Trouble.OTHER, errorCount = 2))
        // 还有缓冲可播时接着试，缓冲用完、停下来等时才报错
        assertEquals(5_000, recovery.retryDelay(5_000, trouble = Trouble.OTHER, errorCount = 20))
        recovery.onPlayerState(Player.STATE_BUFFERING, playWhenReady = true)
        assertEquals(3_000, recovery.retryDelay(3_000, trouble = Trouble.OTHER, errorCount = 3))
        assertEquals(C.TIME_UNSET, recovery.retryDelay(3_000, trouble = Trouble.OTHER, errorCount = 4))
        // 解析失败、文件不存在这些，默认就不该再试
        assertEquals(C.TIME_UNSET, recovery.retryDelay(C.TIME_UNSET, trouble = Trouble.OTHER, errorCount = 1))
        assertFalse(recovery.reconnecting.value)
    }

    @Test
    fun `播起来以后服务器内部出错多试几次`() {
        fun serverError(errorCount: Int) = recovery.retryDelay(5_000, Trouble.SERVER_ERROR, errorCount)
        recovery.onPlayerState(Player.STATE_BUFFERING, playWhenReady = true)
        assertEquals(C.TIME_UNSET, serverError(errorCount = 4))
        recovery.onPlayerState(Player.STATE_READY, playWhenReady = true)
        recovery.onPlayerState(Player.STATE_BUFFERING, playWhenReady = true)
        assertEquals(5_000, serverError(errorCount = NetworkRecovery.SERVER_ERROR_RETRIES))
        assertEquals(C.TIME_UNSET, serverError(errorCount = NetworkRecovery.SERVER_ERROR_RETRIES + 1))
        assertFalse(recovery.reconnecting.value)
    }

    @Test
    fun `特意多攒一些时服务器内部出错，先放攒好的，放完还不行才报错`() {
        val hold = PlaybackHold()
        recovery.hold = hold
        fun serverError() = recovery.retryDelay(5_000, Trouble.SERVER_ERROR, NetworkRecovery.SERVER_ERROR_RETRIES + 1)
        recovery.onPlayerState(Player.STATE_READY, playWhenReady = true)
        recovery.onPlayerState(Player.STATE_BUFFERING, playWhenReady = true)
        hold.isOn = true
        hold.isPlayable = true
        assertEquals(5_000, serverError())
        assertFalse("不再拦着", hold.isOn)
        recovery.onPlayerState(Player.STATE_READY, playWhenReady = true)
        assertEquals(5_000, serverError())
        recovery.onPlayerState(Player.STATE_BUFFERING, playWhenReady = true)
        assertEquals(C.TIME_UNSET, serverError())
        // 攒的还不够平时接着放要的
        hold.isOn = true
        hold.isPlayable = false
        assertEquals(C.TIME_UNSET, serverError())
    }

    @Test
    fun `断网很久之后服务器内部出错，只算连上之后的几次`() {
        recovery.onPlayerState(Player.STATE_READY, playWhenReady = true)
        recovery.onPlayerState(Player.STATE_BUFFERING, playWhenReady = true)
        assertEquals(5_000, lost(errorCount = 30))
        assertTrue(recovery.reconnecting.value)

        assertEquals(5_000, recovery.retryDelay(5_000, Trouble.SERVER_ERROR, errorCount = 31))
        assertFalse(recovery.reconnecting.value)
        assertEquals(
            5_000,
            recovery.retryDelay(5_000, Trouble.SERVER_ERROR, errorCount = 30 + NetworkRecovery.SERVER_ERROR_RETRIES),
        )
        assertEquals(
            C.TIME_UNSET,
            recovery.retryDelay(5_000, Trouble.SERVER_ERROR, errorCount = 31 + NetworkRecovery.SERVER_ERROR_RETRIES),
        )
        // 别的下载任务、下载完又重新开始的，不受影响
        assertEquals(C.TIME_UNSET, recovery.retryDelay(5_000, Trouble.SERVER_ERROR, errorCount = 31, taskId = 1))
        recovery.onLoadTaskConcluded(0)
        assertEquals(C.TIME_UNSET, recovery.retryDelay(5_000, Trouble.SERVER_ERROR, errorCount = 31))
    }

    @Test
    fun `连接失败、超时和服务器暂时不可用算断网`() {
        val http = PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS
        assertEquals(
            Trouble.DISCONNECTED,
            NetworkRecovery.trouble(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED, null),
        )
        assertEquals(
            Trouble.DISCONNECTED,
            NetworkRecovery.trouble(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT, null),
        )
        assertEquals(
            Trouble.OTHER,
            NetworkRecovery.trouble(PlaybackException.ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED, null),
        )
        for (code in listOf(502, 503, 504, 522)) assertEquals(Trouble.DISCONNECTED, NetworkRecovery.trouble(http, code))
        for (code in listOf(500, 501, 508)) assertEquals(Trouble.SERVER_ERROR, NetworkRecovery.trouble(http, code))
        for (code in listOf(401, 403, 404)) assertEquals(Trouble.OTHER, NetworkRecovery.trouble(http, code))
    }
}
