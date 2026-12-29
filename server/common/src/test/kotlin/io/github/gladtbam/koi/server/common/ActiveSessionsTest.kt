package io.github.gladtbam.koi.server.common

import io.github.gladtbam.koi.core.model.OtherDevice
import io.github.gladtbam.koi.core.model.PlayingElsewhere
import org.junit.Assert.assertEquals
import org.junit.Test

class ActiveSessionsTest {
    private val user = "6f1d2c3b-4a59-4e68-8b7c-0d1e2f3a4b5c"

    private fun session(
        id: String,
        device: String = "phone",
        userId: String = "6f1d2c3b4a594e688b7c0d1e2f3a4b5c",
        item: String = """{"Id":"42","Type":"Episode","Name":"第一集"}""",
        activity: String = "2026-12-27T07:42:45.2Z",
        more: String = "",
    ) = """{"Id":"$id","UserId":"$userId","DeviceId":"$device","DeviceName":"Pixel 9","Client":"Jellyfin Android",
        "LastActivityDate":"$activity","SupportsRemoteControl":true,"SupportedCommands":["SomethingNew"],
        "PlayState":{"PositionTicks":7540000000,"MediaSourceId":"source","IsPaused":false}$more,"NowPlayingItem":$item}"""

    private fun read(vararg sessions: String) =
        ActiveSessions.playingElsewhere(sessions.joinToString(",", "[", "]"), user, "koi-tv")

    @Test
    fun `列出同一个账号在别的设备上看的`() {
        assertEquals(listOf(PlayingElsewhere("a", "Pixel 9", "42", 754_000, canStop = true)), read(session("a")))
        val paused = session("a").replace(""""IsPaused":false""", """"IsPaused":true""")
        assertEquals(listOf(true), read(paused).map { it.isPaused })
        assertEquals(listOf("7"), read(session("a", item = """{"Id":"7","Type":"Trailer"}""")).map { it.itemId })
    }

    @Test
    fun `别人的、Koi 自己的、没在播的和不是视频的都不算`() {
        assertEquals(
            emptyList<PlayingElsewhere>(),
            read(
                session("a", userId = "1234"),
                session("b", device = "koi-tv"),
                session("c", item = "null"),
                session("d", item = """{"Id":"7","Type":"Audio"}"""),
                """{"Id":"e","UserId":"6f1d2c3b4a594e688b7c0d1e2f3a4b5c","DeviceId":"web","DeviceName":"Chrome"}""",
            ),
        )
    }

    @Test
    fun `有几台时，刚有动静的在前`() {
        val all =
            read(session("old", activity = "2026-12-27T07:00:00Z"), session("new", activity = "2026-12-27T08:00:00Z"))
        assertEquals(listOf("new", "old"), all.map { it.sessionId })
    }

    @Test
    fun `条目编号换成 Koi 的写法，认不出的不要`() {
        val body = "[${session("a")}]"
        assertEquals("id-42", ActiveSessions.playingElsewhere(body, user, "koi-tv") { "id-$it" }.single().itemId)
        assertEquals(0, ActiveSessions.playingElsewhere(body, user, "koi-tv") { null }.size)
    }

    @Test
    fun `缺了位置和能力时按从头、不能停下算`() {
        val bare = """{"Id":"a","UserId":"$user","DeviceId":"web","Client":"Emby Web","NowPlayingItem":{"Id":"9",""" +
            """"Type":"Movie"}}"""
        assertEquals(listOf(PlayingElsewhere("a", "Emby Web", "9", 0, canStop = false)), read(bare))
    }

    @Test
    fun `读不懂的回应当作没有`() {
        for (body in listOf("", "<html>", "{}", "null", "[1,null]")) {
            assertEquals(emptyList<PlayingElsewhere>(), ActiveSessions.playingElsewhere(body, user, "koi-tv"))
        }
    }

    @Test
    fun `停下的地址里会话编号要转义`() {
        assertEquals("/Sessions/ab%2Fc/Playing/Stop", ActiveSessions.stopPath("ab/c"))
        assertEquals("/Sessions/ab%2Fc/Playing", ActiveSessions.playPath("ab/c"))
    }

    @Test
    fun `能接着播的设备：同一个账号、能遥控、能播视频，没在播的也算`() {
        val video = ""","PlayableMediaTypes":["Audio","Video"]"""
        val all = ActiveSessions.otherDevices(
            listOf(
                session("a", more = video),
                session("b", item = "null", activity = "2026-12-27T08:00:00Z", more = video).replace(
                    "Pixel 9",
                    "Jellyfin Android",
                ),
                session("music", more = ""","PlayableMediaTypes":["Audio"]"""),
                session("unknown"),
                session("closed", more = video).replace(
                    """"SupportsRemoteControl":true""",
                    """"SupportsRemoteControl":false""",
                ),
                session("other", userId = "1234", more = video),
                session("self", device = "koi-tv", more = video),
            ).joinToString(",", "[", "]"),
            user,
            "koi-tv",
        )
        val expected =
            listOf(
                OtherDevice("b", "Jellyfin Android", app = null),
                OtherDevice("a", "Pixel 9", "Jellyfin Android", isPlaying = true),
            )
        assertEquals(expected, all)
    }
}
