package io.github.gladtbam.koi.core.data

import androidx.datastore.core.DataStore
import io.github.gladtbam.koi.core.model.Loudness
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.PictureSize
import io.github.gladtbam.koi.core.model.StereoSide
import io.github.gladtbam.koi.core.model.SubtitleTiming
import io.github.gladtbam.koi.core.model.VideoDecoding
import io.github.gladtbam.koi.core.testing.testSession
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.descriptors.elementNames
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RememberedChoicesTest {

    private val store = object : DataStore<PlaybackMemory> {
        override val data = MutableStateFlow(PlaybackMemory())

        override suspend fun updateData(transform: suspend (PlaybackMemory) -> PlaybackMemory) =
            transform(data.value).also { data.value = it }
    }
    private val memory = DataStorePlaybackMemoryRepository(store)
    private val remembered = DataStoreRememberedChoices(store)

    private val series = MediaItem(id = "series", type = MediaType.SERIES, name = "剧")
    private val episode = MediaItem(id = "e1", type = MediaType.EPISODE, name = "第一集", seriesId = "series")

    private val japanese = AudioTrackTraits(language = "jpn")
    private val simplified = SubtitleTrackTraits(language = "chi", title = "简体")
    private val version = VersionTraits("4K", resolution = 2160)

    private suspend fun of(item: MediaItem) = remembered.of(testSession, item).first()

    private suspend fun rememberEverything() = with(memory) {
        rememberVersion(testSession, "series", version)
        rememberAudio(testSession, "series", japanese)
        rememberSubtitle(testSession, "series", simplified)
        rememberSecondarySubtitle(testSession, "series", SubtitleTrackTraits(language = "jpn"))
        rememberSubtitleDelay(testSession, "e1", "v1", 500)
        rememberSubtitleDrift(testSession, "series", 41)
        rememberPictureSize(testSession, "series", PictureSize.FILL)
        rememberVideoDecoding(testSession, "series", VideoDecoding.SOFTWARE)
        rememberVolumeBoost(testSession, "series", 6)
        rememberStereoSide(testSession, "series", StereoSide.LEFT)
    }

    @Test
    fun `没改过的不列，一部剧的各集和剧集页列的一样，字幕时间只在那一集上`() = runTest {
        assertEquals(emptyList<RememberedChoice>(), of(series))
        rememberEverything()
        val shared = listOf(
            RememberedChoice.Version(version),
            RememberedChoice.Audio(japanese),
            RememberedChoice.Subtitle(simplified),
            RememberedChoice.SecondarySubtitle(SubtitleTrackTraits(language = "jpn")),
            RememberedChoice.SubtitleDrift,
            RememberedChoice.Picture(PictureSize.FILL),
            RememberedChoice.Decoding(VideoDecoding.SOFTWARE),
            RememberedChoice.Boost(6),
            RememberedChoice.Side(StereoSide.LEFT),
        )
        assertEquals(shared, of(series))
        val time = RememberedChoice.SubtitleTime(500, aligned = false)
        assertEquals(shared.take(4) + time + shared.drop(4), of(episode))
        assertEquals(shared, of(episode.copy(id = "e10")))
    }

    @Test
    fun `一样一样清除，别的都还在`() = runTest {
        rememberEverything()
        var left = of(episode)
        while (left.isNotEmpty()) {
            val gone = left[left.size / 2]
            remembered.forget(testSession, episode, gone)
            assertEquals(left - gone, of(episode))
            left = left - gone
        }
        assertEquals(PlaybackMemory(), store.data.value)
    }

    @Test
    fun `关掉字幕也算选过，清除以后重新自动选`() = runTest {
        memory.rememberSubtitle(testSession, "series", simplified)
        memory.rememberSubtitle(testSession, "series", null)
        assertEquals(listOf(RememberedChoice.Subtitle(null)), of(series))
        remembered.forget(testSession, series, of(series).single())
        assertNull(memory.trackPreference(testSession, "series"))
    }

    @Test
    fun `全部清除只清这一部的，量到的响度和别的剧不动`() = runTest {
        rememberEverything()
        memory.rememberLoudness(testSession, "series", Loudness(-20f, 60f))
        memory.rememberAudio(testSession, "other", japanese)
        memory.rememberSubtitleDelay(testSession, "e2", "v1", 300)
        val aligned = AlignedSubtitle(SubtitleTiming(200, 0))
        memory.rememberAlignedSubtitle(testSession, "e1", "v1", "chi", aligned)

        remembered.forget(testSession, episode, null)

        assertEquals(emptyList<RememberedChoice>(), of(episode))
        assertEquals(emptyMap<String, AlignedSubtitle>(), memory.alignedSubtitles(testSession, "e1", "v1"))
        assertEquals(Loudness(-20f, 60f), memory.loudness(testSession, "series"))
        assertEquals(japanese, memory.trackPreference(testSession, "other")?.audio)
        assertEquals(300L, memory.subtitleDelayMillis(testSession, "e2", "v1"))
    }

    @Test
    fun `外挂字幕说过不要对齐的，和对齐过的分开列、分开清除`() = runTest {
        suspend fun remember(subtitle: String, aligned: AlignedSubtitle) =
            memory.rememberAlignedSubtitle(testSession, "e1", "v1", subtitle, aligned)
        val time = RememberedChoice.SubtitleTime(0, aligned = true)
        val declined = RememberedChoice.NoAlignment
        remember("chi", AlignedSubtitle(timing = null, settled = true))
        assertEquals("只记了这一样也列得出来", listOf(declined), of(episode))
        // 对齐以后又自己调回原来的
        remember("chi", AlignedSubtitle(SubtitleTiming(0, 0), settled = true))
        assertEquals(listOf(declined), of(episode))
        remember("eng", AlignedSubtitle(SubtitleTiming(0, 40)))
        assertEquals(listOf(time, declined), of(episode))

        remembered.forget(testSession, episode, time)
        assertEquals(listOf(declined), of(episode))
        remembered.forget(testSession, episode, declined)
        assertEquals(PlaybackMemory(), store.data.value)
    }

    @Test
    fun `按剧记的每一种都列得出来、清得掉，以后加了新的也不能漏`() = runTest {
        rememberEverything()
        memory.rememberAlignedSubtitle(testSession, "e1", "v1", "chi", AlignedSubtitle(SubtitleTiming(200, 0)))
        memory.rememberAlignedSubtitle(testSession, "e1", "v1", "eng", AlignedSubtitle(timing = null, settled = true))
        val saved = Json.encodeToJsonElement(PlaybackMemory.serializer(), store.data.value).jsonObject
        // 响度是自动量的，不是选的
        val names = PlaybackMemory.serializer().descriptor.elementNames.toSet() - "loudness"
        assertEquals("rememberEverything 里补上", names, saved.filterValues { it.jsonObject.isNotEmpty() }.keys)
        remembered.forget(testSession, episode, null)
        assertEquals(PlaybackMemory(), store.data.value)
    }
}
