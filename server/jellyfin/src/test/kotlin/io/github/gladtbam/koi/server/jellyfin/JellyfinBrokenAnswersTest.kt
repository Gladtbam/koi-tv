package io.github.gladtbam.koi.server.jellyfin

import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.testing.BrokenAnswers
import org.junit.Test

class JellyfinBrokenAnswersTest {
    private val session = Session(
        server = ServerInfo(
            id = "server",
            name = "NAS",
            version = "10.11.0",
            baseUrl = "http://nas",
            type = ServerType.JELLYFIN,
        ),
        userId = "00000000-0000-0000-0000-000000000099",
        userName = "koi",
        accessToken = "token",
    )

    @Volatile
    private var answer = ""

    @Test(timeout = 120_000)
    fun `服务器返回的内容坏了时当作读取失败`() {
        val api = FakeJellyfinApi { answer }
        BrokenAnswers(session, JellyfinLibraryService(api.clients), JellyfinPlaybackService(api.clients)).check {
            answer = String(it)
            api.requests.clear()
            api.bodies.clear()
        }
    }
}
