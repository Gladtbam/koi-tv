package io.github.gladtbam.koi.feature.player

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import io.github.gladtbam.koi.core.model.ServerDown
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.ui.LocalReconnections
import io.github.gladtbam.koi.core.ui.LocalServerDown
import io.github.gladtbam.koi.core.uitest.KoiScreen
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** 播放页的出错提示：连不上服务器时，恢复以后自动重试。 */
class ErrorOverlayTest {

    @get:Rule
    val screen = KoiScreen()

    private val lostNetwork = PlayerError.Playback(PlaybackErrorKind.NETWORK, "ERROR_CODE_IO")

    @Test
    fun 连不上的恢复后自动重试_别的错误不试() {
        var reconnections by mutableIntStateOf(0)
        var error by mutableStateOf<PlayerError>(PlayerError.Load(ServerError.CONNECTION_REFUSED))
        var retried = 0
        screen.show {
            CompositionLocalProvider(LocalReconnections provides reconnections) {
                ErrorOverlay(error, onRetry = { retried++ }, onExit = {})
            }
        }
        reconnections++
        screen.compose.waitForIdle()
        assertEquals(1, retried)
        error = lostNetwork
        screen.compose.waitForIdle()
        reconnections++
        screen.compose.waitForIdle()
        assertEquals(2, retried)
        error = PlayerError.Playback(PlaybackErrorKind.DECODER, "ERROR_CODE_DECODING")
        screen.compose.waitForIdle()
        reconnections++
        screen.compose.waitForIdle()
        assertEquals(2, retried)
    }

    @Test
    fun 服务器说过要重启时不说成网络有问题() {
        var down by mutableStateOf<ServerDown?>(ServerDown.RESTARTING)
        var network = ""
        screen.show {
            network = stringResource(R.string.player_error_network)
            CompositionLocalProvider(LocalServerDown provides down) {
                ErrorOverlay(lostNetwork, onRetry = {}, onExit = {})
            }
        }
        screen.compose.waitForIdle()
        screen.compose.onAllNodesWithText(network, substring = true).assertCountEquals(0)
        down = null
        screen.compose.waitForIdle()
        screen.compose.onAllNodesWithText(network, substring = true).assertCountEquals(1)
    }
}
