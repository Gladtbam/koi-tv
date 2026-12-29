package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.data.AudioTrackTraits
import io.github.gladtbam.koi.core.data.PlaybackMemoryRepository
import io.github.gladtbam.koi.core.data.subtitles.LocalSubtitles
import io.github.gladtbam.koi.core.data.subtitles.SubtitleImport
import io.github.gladtbam.koi.core.data.subtitles.SubtitleItem
import io.github.gladtbam.koi.core.data.traits
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.testing.FakePlaybackMemoryRepository
import io.github.gladtbam.koi.core.testing.testSession
import java.io.File
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TrackChoicesTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val memory = FakePlaybackMemoryRepository()
    private val store by lazy {
        LocalSubtitles(File(folder.root, "subtitles"), { Long.MAX_VALUE }, EmptyCoroutineContext)
    }
    private val chinese = subtitleTrack(3, "chi")
    private val english = subtitleTrack(4, "eng")
    private val japanese = audioTrack(1, "jpn")
    private val version = mediaVersion(listOf(japanese, audioTrack(2, "eng")), listOf(chinese, english))

    private val remembered get() = memory.tracks["${testSession.key}/series"]

    @Test
    fun `选的音轨和字幕按剧记下，关掉字幕也记`() = runTest {
        val choices = TrackChoices(memory, store, this)
        val playing = playing(version = version)
        choices.audio(playing, 1)
        choices.subtitle(playing, 3)
        choices.secondarySubtitle(playing, 4)
        choices.awaitSaved()
        assertEquals(japanese.traits(), remembered?.audio)
        assertEquals(chinese.traits(), remembered?.subtitle)
        assertEquals(english.traits(), remembered?.secondarySubtitle)

        choices.subtitle(playing, null)
        choices.awaitSaved()
        assertEquals(true, remembered?.subtitlesOff)
        assertEquals(japanese.traits(), remembered?.audio)
    }

    @Test
    fun `不认识的轨道不记，不把原来记的冲掉`() = runTest {
        val choices = TrackChoices(memory, store, this)
        val playing = playing(version = version)
        choices.subtitle(playing, 3)
        choices.audio(playing, 9)
        choices.subtitle(playing, 9)
        choices.secondarySubtitle(playing, 9)
        choices.awaitSaved()
        assertEquals(chinese.traits(), remembered?.subtitle)
        assertNull(remembered?.audio)
        assertNull(remembered?.secondarySubtitle)
    }

    @Test
    fun `从手机传来的字幕只对这一集记，不影响这部剧`() = runTest {
        val item = SubtitleItem(testSession.server.id, "e1")
        val file = folder.newFile("字幕.srt").apply { writeText("1\n00:00:01,000 --> 00:00:02,000\n你好\n") }
        val added = (store.import(item, "字幕.srt", file) as SubtitleImport.Added).subtitle
        store.select(item, null)

        val choices = TrackChoices(memory, store, this)
        val playing = playing(version = version).apply { useLocalSubtitles(store.load(item)) }
        choices.subtitle(playing, added.trackIndex)
        choices.secondarySubtitle(playing, added.trackIndex)
        choices.awaitSaved()
        assertEquals(added.id, store.load(item).selectedId)
        assertNull(remembered)

        // 换回片子自己的字幕：这一集不再用传来的那条
        choices.subtitle(playing, 3)
        choices.awaitSaved()
        assertNull(store.load(item).selectedId)
        assertEquals(chinese.traits(), remembered?.subtitle)
    }

    @Test
    fun `按选的先后存，先选的存得慢也不会盖掉后选的`() = runTest {
        var slow = true
        val saved = mutableListOf<AudioTrackTraits>()
        val slowMemory = object : PlaybackMemoryRepository by memory {
            override suspend fun rememberAudio(session: Session, group: String, audio: AudioTrackTraits) {
                if (slow) delay(1_000).also { slow = false }
                saved += audio
            }
        }
        val choices = TrackChoices(slowMemory, store, this)
        val playing = playing(version = version)
        choices.audio(playing, 1)
        choices.audio(playing, 2)
        choices.awaitSaved()
        assertEquals(listOf("jpn", "eng"), saved.map { it.language })
    }
}
