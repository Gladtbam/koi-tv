package io.github.gladtbam.koi.core.data.lan

import io.github.gladtbam.koi.core.testing.FakeLocalNetworkAccess
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LanPageControllerTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val server by lazy {
        object : LanServer("测试", tmp.root) {
            override fun answer(
                request: Request,
                lang: PageLanguage,
                input: InputStream,
                output: OutputStream,
            ): Boolean = error("用不到")
        }
    }

    @After
    fun stop() = server.stop()

    @Test
    fun `没有允许连接局域网时先问，还是不允许就不开端口`() = runBlocking {
        val localNetwork = FakeLocalNetworkAccess(allowed = false)
        val page = LanPageController(server, localNetwork, TestScope().backgroundScope)
        page.start()
        page.state.first { it == LanPageState.NotAllowed }
        assertEquals(1, localNetwork.requests.size)
        assertNull(server.port)
        page.stop()
    }

    @Test
    fun `附带的网页不问，允许了才开`() = runBlocking {
        val localNetwork = FakeLocalNetworkAccess(allowed = false)
        val page = LanPageController(server, localNetwork, TestScope().backgroundScope, mayAsk = false)
        page.start()
        page.state.first { it == LanPageState.NotAllowed }
        assertEquals(0, localNetwork.requests.size)
        page.stop()

        localNetwork.answer(allowed = true)
        page.start()
        page.state.first { it is LanPageState.Ready }
        page.stop()
    }
}
