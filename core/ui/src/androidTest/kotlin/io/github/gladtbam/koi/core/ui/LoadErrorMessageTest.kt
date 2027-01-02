package io.github.gladtbam.koi.core.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.unit.dp
import io.github.gladtbam.koi.core.model.ServerDown
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.uitest.KoiScreen
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class LoadErrorMessageTest {

    @get:Rule
    val screen = KoiScreen()

    @Test
    fun 重新连得上以后_停在连不上的提示上的页面自动重试() {
        var reconnections by mutableIntStateOf(1)
        var shown by mutableStateOf(listOf(ServerError.UNREACHABLE, ServerError.ITEM_NOT_FOUND))
        val retried = mutableListOf<ServerError>()
        screen.show {
            CompositionLocalProvider(LocalReconnections provides reconnections) {
                Column {
                    for (error in shown) {
                        LoadErrorMessage(error, { retried += error }, Modifier.height(160.dp), takesFocus = false)
                    }
                }
            }
        }
        // 以前重新连上过，不算这一次的
        screen.compose.waitForIdle()
        assertEquals(emptyList<ServerError>(), retried)

        reconnections++
        screen.compose.waitForIdle()
        assertEquals(listOf(ServerError.UNREACHABLE), retried)

        // UNKNOWN：服务器有回应，但自己出了错
        for (error in listOf(ServerError.SECURE_CONNECTION_FAILED, ServerError.UNKNOWN)) {
            shown = listOf(error)
            retried.clear()
            screen.compose.waitForIdle()
            reconnections++
            screen.compose.waitForIdle()
            assertEquals(listOf(error), retried)
        }
    }

    @Test
    fun 服务器说过要重启时_连不上和它自己出错都写明_别的错误照常写() {
        var error by mutableStateOf(ServerError.UNREACHABLE)
        var restarting = ""
        screen.show {
            restarting = stringResource(R.string.ui_error_server_restarting)
            CompositionLocalProvider(LocalServerDown provides ServerDown.RESTARTING) { LoadErrorMessage(error, {}) }
        }
        screen.node(restarting).assertIsDisplayed()

        error = ServerError.UNKNOWN
        screen.compose.waitForIdle()
        screen.node(restarting).assertIsDisplayed()

        error = ServerError.ITEM_NOT_FOUND
        screen.compose.waitForIdle()
        screen.node(restarting).assertDoesNotExist()
    }

    @Test
    fun 用户在左侧导航上时先不重试_离开以后再试() {
        var reconnections by mutableIntStateOf(0)
        var inDrawer by mutableStateOf(true)
        var retried = 0
        screen.show {
            CompositionLocalProvider(LocalReconnections provides reconnections) {
                HoldReconnections(inDrawer) { LoadErrorMessage(ServerError.UNREACHABLE, { retried++ }) }
            }
        }
        reconnections++
        screen.compose.waitForIdle()
        assertEquals(0, retried)
        inDrawer = false
        screen.compose.waitForIdle()
        assertEquals(1, retried)
    }

    @Test
    fun 连不上时写着使用说明的地址_别的错误和服务器正在重启时不写() {
        var error by mutableStateOf(ServerError.UNREACHABLE)
        var down by mutableStateOf<ServerDown?>(null)
        var address = ""
        screen.show {
            address = stringResource(R.string.ui_connection_help_url).substringAfter("://")
            CompositionLocalProvider(LocalServerDown provides down) { LoadErrorMessage(error, {}) }
        }
        screen.node(address).assertIsDisplayed()

        down = ServerDown.RESTARTING
        screen.compose.waitForIdle()
        screen.node(address).assertDoesNotExist()

        down = null
        error = ServerError.ITEM_NOT_FOUND
        screen.compose.waitForIdle()
        screen.node(address).assertDoesNotExist()
    }
}
