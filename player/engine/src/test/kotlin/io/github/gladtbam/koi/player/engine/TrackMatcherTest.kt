package io.github.gladtbam.koi.player.engine

import io.github.gladtbam.koi.core.model.AudioTrack
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.SubtitleTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackMatcherTest {

    private fun audio(index: Int, language: String?) = AudioTrack(
        index,
        codec = "aac",
        profile = null,
        language = language,
        title = null,
        channels = 2,
        isDefault = false,
    )

    private fun subtitle(index: Int, language: String?, external: Boolean = false) = SubtitleTrack(
        index,
        codec = "ass",
        language = language,
        title = null,
        isDefault = false,
        isForced = false,
        isExternal = external,
        isHearingImpaired = false,
    )

    private fun version(audio: List<AudioTrack>, subtitles: List<SubtitleTrack>) = MediaVersion(
        id = "v", name = "v", container = "mkv", sizeBytes = null, bitrate = null, video = null,
        audioTracks = audio, subtitleTracks = subtitles, defaultAudioIndex = null, defaultSubtitleIndex = null,
    )

    private fun track(group: Int, type: PlayerTrack.Type, language: String?, id: String? = "$group") =
        PlayerTrack(group, type, formatId = id, language = language, supported = true, selected = false)

    @Test
    fun `数量一致时按顺序对应`() {
        val match = TrackMatcher.match(
            version(
                audio = listOf(audio(1, "jpn"), audio(2, "chi")),
                subtitles = listOf(subtitle(3, "chi"), subtitle(4, "eng")),
            ),
            listOf(
                track(1, PlayerTrack.Type.AUDIO, "ja"),
                track(2, PlayerTrack.Type.AUDIO, "zh"),
                track(3, PlayerTrack.Type.TEXT, "zh"),
                track(4, PlayerTrack.Type.TEXT, "en"),
            ),
        )

        assertEquals(mapOf(1 to 1, 2 to 2), match.audio.mapValues { it.value.groupIndex })
        assertEquals(mapOf(3 to 3, 4 to 4), match.subtitles.mapValues { it.value.groupIndex })
    }

    @Test
    fun `播放器列出的顺序和文件不同时按轨道号对应`() {
        // 冰海战记 S2E1：文件里依次是 FLAC、TrueHD、AC-3、AAC（轨道号 2–5），播放器列成了 2、5、3、4
        val match = TrackMatcher.match(
            version(
                audio = listOf(audio(1, "jpn"), audio(2, "eng"), audio(3, "eng"), audio(4, "eng")),
                subtitles = emptyList(),
            ),
            listOf(
                track(0, PlayerTrack.Type.AUDIO, "ja", id = "2"),
                track(1, PlayerTrack.Type.AUDIO, "en", id = "5"),
                track(2, PlayerTrack.Type.AUDIO, "en", id = "3"),
                track(3, PlayerTrack.Type.AUDIO, "en", id = "4"),
            ),
        )

        assertEquals(mapOf(1 to 0, 2 to 2, 3 to 3, 4 to 1), match.audio.mapValues { it.value.groupIndex })
    }

    @Test
    fun `轨道号带来源序号也能排序`() {
        val ordered = TrackMatcher.inFileOrder(
            listOf(
                track(0, PlayerTrack.Type.TEXT, "zh", id = "0:12"),
                track(1, PlayerTrack.Type.TEXT, "en", id = "0:9"),
            ),
        )

        assertEquals(listOf(1, 0), ordered.map { it.groupIndex })
    }

    @Test
    fun `轨道号读不出来时保持播放器的顺序`() {
        val tracks = listOf(
            track(0, PlayerTrack.Type.AUDIO, "ja", id = "1/257"),
            track(1, PlayerTrack.Type.AUDIO, "en", id = "1/256"),
        )

        assertEquals(tracks, TrackMatcher.inFileOrder(tracks))
    }

    @Test
    fun `播放器跳过了一条轨道时用语言对齐`() {
        // 服务器有三条字幕，播放器不认识中间那条英文字幕
        val match = TrackMatcher.match(
            version(emptyList(), listOf(subtitle(2, "chi"), subtitle(3, "eng"), subtitle(4, "jpn"))),
            listOf(track(5, PlayerTrack.Type.TEXT, "zh"), track(6, PlayerTrack.Type.TEXT, "ja")),
        )

        assertEquals(mapOf(2 to 5, 4 to 6), match.subtitles.mapValues { it.value.groupIndex })
    }

    @Test
    fun `外挂字幕按标记对应，不管顺序`() {
        val match = TrackMatcher.match(
            version(emptyList(), listOf(subtitle(2, "chi"), subtitle(7, "chi", external = true))),
            listOf(
                track(3, PlayerTrack.Type.TEXT, "zh", id = "1:${TrackMatcher.externalSubtitleId(7)}"),
                track(4, PlayerTrack.Type.TEXT, "zh", id = "0:3"),
            ),
        )

        assertEquals(mapOf(2 to 4, 7 to 3), match.subtitles.mapValues { it.value.groupIndex })
    }

    @Test
    fun `语言代码统一后比较`() {
        assertEquals("zho", TrackMatcher.normalizeLanguage("chi"))
        assertEquals("zho", TrackMatcher.normalizeLanguage("zh-Hans"))
        assertEquals("deu", TrackMatcher.normalizeLanguage("de"))
        assertTrue(TrackMatcher.sameLanguage("chi", "zh"))
        assertTrue(TrackMatcher.sameLanguage("und", "en"))
        assertFalse(TrackMatcher.sameLanguage("jpn", "zh"))
    }

    @Test
    fun `服务器转出来的流：唯一的音轨对应请求的那条，所有字幕按标记对应`() {
        val match = TrackMatcher.match(
            version(
                audio = listOf(audio(1, "jpn"), audio(2, "chi")),
                subtitles = listOf(subtitle(3, "chi"), subtitle(4, "eng"), subtitle(9, "chi", external = true)),
            ),
            listOf(
                track(0, PlayerTrack.Type.AUDIO, "zh", id = "0:audio"),
                track(1, PlayerTrack.Type.TEXT, "zh", id = "1:${TrackMatcher.externalSubtitleId(3)}"),
                track(2, PlayerTrack.Type.TEXT, "zh", id = "2:${TrackMatcher.externalSubtitleId(9)}"),
            ),
            TrackLayout.ServerStream(audioIndex = 2),
        )

        assertEquals(setOf(2), match.audio.keys)
        assertEquals(0, match.audio.getValue(2).groupIndex)
        assertEquals(mapOf(3 to 1, 9 to 2), match.subtitles.mapValues { it.value.groupIndex })
    }

    @Test
    fun `服务器没列出轨道时，播放器读到的轨道用负的序号列出来`() {
        val match = TrackMatcher.match(
            version(audio = emptyList(), subtitles = listOf(subtitle(9, "chi", external = true))),
            listOf(
                track(0, PlayerTrack.Type.AUDIO, "ja"),
                track(1, PlayerTrack.Type.AUDIO, "en"),
                track(2, PlayerTrack.Type.TEXT, "zh"),
                track(3, PlayerTrack.Type.TEXT, "zh", id = TrackMatcher.externalSubtitleId(9)),
            ),
        )

        assertEquals(
            mapOf(TrackMatcher.playerOnlyIndex(0) to 0, TrackMatcher.playerOnlyIndex(1) to 1),
            match.playerOnlyAudio().mapValues { it.value.groupIndex },
        )
        assertEquals(
            mapOf(TrackMatcher.playerOnlyIndex(2) to 2),
            match.playerOnlySubtitles().mapValues { it.value.groupIndex },
        )
        assertEquals(3, match.subtitles.getValue(9).groupIndex)
        assertTrue(match.audio.keys.all { TrackMatcher.isPlayerOnly(it) })
    }

    @Test
    fun `服务器漏了一条时，只把没对上的那条加进来`() {
        val match = TrackMatcher.match(
            version(audio = listOf(audio(1, "jpn")), subtitles = emptyList()),
            listOf(track(0, PlayerTrack.Type.AUDIO, "en"), track(1, PlayerTrack.Type.AUDIO, "ja")),
        )

        assertEquals(1, match.audio.getValue(1).groupIndex)
        assertEquals(
            mapOf(TrackMatcher.playerOnlyIndex(0) to 0),
            match.playerOnlyAudio().mapValues { it.value.groupIndex },
        )
    }

    @Test
    fun `播放器读到的不比服务器多时不加，免得同一条列两次`() {
        val match = TrackMatcher.match(
            version(audio = listOf(audio(1, "jpn"), audio(2, "chi")), subtitles = emptyList()),
            listOf(track(0, PlayerTrack.Type.AUDIO, "en")),
        )

        assertTrue(match.playerOnlyAudio().isEmpty())
    }

    @Test
    fun `服务器转出来的流不加播放器的轨道`() {
        val match = TrackMatcher.match(
            version(audio = emptyList(), subtitles = emptyList()),
            listOf(track(0, PlayerTrack.Type.AUDIO, "ja"), track(1, PlayerTrack.Type.TEXT, "zh")),
            TrackLayout.ServerStream(audioIndex = null),
        )

        assertTrue(match.playerOnlyAudio().isEmpty())
        assertTrue(match.playerOnlySubtitles().isEmpty())
    }

    @Test
    fun `播放器的轨道序号和服务器的分得开`() {
        assertTrue(TrackMatcher.isPlayerOnly(TrackMatcher.playerOnlyIndex(0)))
        assertFalse(TrackMatcher.isPlayerOnly(0))
        assertFalse(TrackMatcher.isPlayerOnly(-1))
    }
}
