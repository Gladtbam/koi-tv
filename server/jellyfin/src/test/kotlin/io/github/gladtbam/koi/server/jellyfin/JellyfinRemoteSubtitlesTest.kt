package io.github.gladtbam.koi.server.jellyfin

import io.github.gladtbam.koi.core.model.RemoteSubtitle
import java.util.UUID
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.jellyfin.sdk.model.api.RemoteSubtitleInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class JellyfinRemoteSubtitlesTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `搜到的字幕换成 Koi 的模型，没有编号的跳过`() {
        val results = json.decodeFromString(
            ListSerializer(RemoteSubtitleInfo.serializer()),
            """
            [
              {"ThreeLetterISOLanguageName":"chi","Id":"srt-zh-123","ProviderName":"Open Subtitles",
               "Name":"Movie.2019.1080p.zh.srt","Format":"srt","Author":"someone","Comment":"同步好",
               "CommunityRating":8.5,"DownloadCount":1234,"Forced":false,"HearingImpaired":true,
               "AiTranslated":false,"MachineTranslated":true},
              {"Name":"没有编号","Format":"ass"},
              {"Id":"ass-1","Format":"ass","ProviderName":"Shooter"}
            ]
            """.trimIndent(),
        )
        assertEquals(
            listOf(
                RemoteSubtitle(
                    id = "srt-zh-123",
                    name = "Movie.2019.1080p.zh.srt",
                    provider = "Open Subtitles",
                    format = "srt",
                    language = "chi",
                    author = "someone",
                    comment = "同步好",
                    downloadCount = 1234,
                    rating = 8.5f,
                    isHearingImpaired = true,
                    machineTranslated = true,
                ),
                // 没有名字时显示编号
                RemoteSubtitle(id = "ass-1", name = "ass-1", provider = "Shooter", format = "ass", language = null),
            ),
            results.mapNotNull { it.toRemoteSubtitle() },
        )
    }

    @Test
    fun `版本编号换成条目的 UUID`() {
        val id = UUID.fromString("6f4464e7-4b06-e2d3-d152-ec58451ca24a")
        assertEquals(id, jellyfinIdOrNull("6f4464e74b06e2d3d152ec58451ca24a"))
        assertEquals(id, jellyfinIdOrNull("6f4464e7-4b06-e2d3-d152-ec58451ca24a"))
        assertEquals(id, jellyfinIdOrNull("6F4464E74B06E2D3D152EC58451CA24A"))
        assertNull(jellyfinIdOrNull("mediasource_417"))
        assertNull(jellyfinIdOrNull("6f4464e74b06e2d3d152ec58451ca24"))
        assertNull(jellyfinIdOrNull("6f4464e74b06e2d3d152ec58451ca24g"))
    }
}
