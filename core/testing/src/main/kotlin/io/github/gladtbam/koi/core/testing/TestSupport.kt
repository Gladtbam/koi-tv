package io.github.gladtbam.koi.core.testing

import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import java.lang.reflect.Proxy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.rules.TestWatcher
import org.junit.runner.Description

val testServer = ServerInfo(
    id = "server-1",
    name = "家里的 NAS",
    version = "12.0.0",
    type = ServerType.JELLYFIN,
    baseUrl = "http://192.168.1.10:8096",
)

val testSession = Session(testServer, userId = "user-1", userName = "小明", accessToken = "token-1")

/** 接口里测试用不到的方法，调用就报错。写替身时用 `by unused()`，只实现用到的。 */
inline fun <reified T : Any> unused(): T =
    Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ ->
        error("测试里用不到：${method.name}")
    } as T

/** 页面正显示着：有人在收集界面状态。盖在下面的页面要晚一些才刷新，见 PlaybackEvents.refreshOnChange。 */
fun showing(state: StateFlow<*>) {
    CoroutineScope(Dispatchers.Unconfined).launch { state.collect {} }
}

@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule(
    private val dispatcher: TestDispatcher = UnconfinedTestDispatcher(),
) : TestWatcher() {
    override fun starting(description: Description) = Dispatchers.setMain(dispatcher)

    override fun finished(description: Description) = Dispatchers.resetMain()
}
