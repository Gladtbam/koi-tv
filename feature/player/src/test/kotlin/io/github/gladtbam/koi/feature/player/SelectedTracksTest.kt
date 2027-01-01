package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.data.subtitles.LocalSubtitles
import io.github.gladtbam.koi.core.data.subtitles.withLocalSubtitles
import io.github.gladtbam.koi.core.data.traits
import io.github.gladtbam.koi.core.testing.FakePlaybackMemoryRepository
import io.github.gladtbam.koi.core.testing.testSession
import io.github.gladtbam.koi.player.engine.PlayerTrack
import io.github.gladtbam.koi.player.engine.TrackMatcher
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class SelectedTracksTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val memory = FakePlaybackMemoryRepository()
    private val stage = stage().apply {
        playing = playing(
            version = mediaVersion(
                listOf(audioTrack(1, "jpn"), audioTrack(2, "eng")),
                listOf(subtitleTrack(3, "chi"), subtitleTrack(4, "eng"), subtitleTrack(5, "fre")),
            ),
        )
    }
    private val done = mutableListOf<String>()

    /** 播放器里的轨道：法语字幕解不了。 */
    private var tracks = listOf(
        PlayerTrack(0, PlayerTrack.Type.AUDIO, "1", "jpn", supported = true, selected = true),
        PlayerTrack(1, PlayerTrack.Type.AUDIO, "2", "eng", supported = true, selected = false),
        PlayerTrack(2, PlayerTrack.Type.TEXT, "3", "chi", supported = true, selected = false),
        PlayerTrack(3, PlayerTrack.Type.TEXT, "4", "eng", supported = true, selected = false),
        PlayerTrack(4, PlayerTrack.Type.TEXT, "5", "fre", supported = false, selected = false),
    )

    private val engine = object : SelectedTracks.Engine {
        var ready = true

        override fun selectAudio(track: PlayerTrack?) {
            done += "音轨 ${track?.language}"
        }

        override fun selectSubtitle(track: PlayerTrack?) {
            done += "字幕 ${track?.language}"
        }

        override fun selectSecondary(track: PlayerTrack?, index: Int?): Boolean {
            done += "第二条 ${track?.language}"
            assertEquals("序号和轨道要对得上", track?.formatId, index?.toString())
            return ready
        }
    }

    private fun TestScope.selected() = SelectedTracks(
        stage,
        TrackChoices(memory, LocalSubtitles(folder.newFolder(), io = EmptyCoroutineContext), this),
        engine,
        canSwitchViaServer = { true },
        onChanged = { done += if (it) "字幕变了" else "音轨变了" },
    )

    /** 播放器报告选中了 [groups] 这几条。 */
    private fun SelectedTracks.report(vararg groups: Int) {
        tracks = tracks.map { it.copy(selected = it.groupIndex in groups) }
        onTracks(tracks)
    }

    @Test
    fun `读出轨道之前是想要的那条，读出来时设上，之后看播放器选中了哪条`() = runTest {
        val selected = selected()
        selected.want(audio = 2, subtitle = 3, secondary = 4)
        selected.onNewPlayer()
        assertEquals(listOf(2, 3, 4), listOf(selected.audio, selected.subtitle, selected.secondary))
        assertEquals(emptyList<String>(), done)

        selected.report(0)
        assertEquals(listOf("音轨 eng", "字幕 chi", "第二条 eng", "音轨变了"), done)
        assertEquals(listOf(1, null, 4), listOf(selected.audio, selected.subtitle, selected.secondary))

        done.clear()
        selected.report(1, 2)
        assertEquals(listOf("字幕变了"), done)
        assertEquals(listOf(2, 3), listOf(selected.audio, selected.subtitle))
        assertEquals(2, stage.ready?.selectedAudio)
        // 选中的没变就不再告诉别人
        done.clear()
        selected.report(1, 2)
        assertEquals(emptyList<String>(), done)
    }

    @Test
    fun `服务器上多了一条字幕，同一个序号成了另一条时，也算字幕变了`() = runTest {
        val selected = selected()
        selected.want(audio = 1, subtitle = 3, secondary = null)
        selected.onNewPlayer()
        selected.report(0, 2)
        done.clear()
        val item = stage.playing!!
        item.version = item.version.copy(
            subtitleTracks = listOf(subtitleTrack(3, "chi").copy(title = "刚下载的"), subtitleTrack(4, "chi")),
        )
        selected.want(audio = 1, subtitle = 3, secondary = null)
        selected.onNewPlayer()
        selected.report(0, 2)
        assertEquals(listOf("音轨 jpn", "字幕 chi", "第二条 null", "字幕变了"), done)
    }

    @Test
    fun `新的播放器还没读出轨道时选的字幕先记下，读出来时用它`() = runTest {
        val selected = selected()
        selected.want(audio = 1, subtitle = 3, secondary = 4)
        selected.onNewPlayer()
        selected.selectSubtitle(4)
        assertEquals(listOf(4, null), listOf(selected.subtitle, selected.secondary))
        selected.selectSecondary(3)
        done.clear()
        selected.report(0)
        assertEquals(listOf("音轨 jpn", "字幕 eng", "第二条 chi", "音轨变了"), done)

        selected.onNewPlayer()
        selected.selectSubtitle(null)
        done.clear()
        selected.report(0)
        assertEquals(listOf("音轨 jpn", "字幕 null", "第二条 null"), done)
    }

    @Test
    fun `想要的字幕显示不了时关掉，不换成别的`() = runTest {
        val selected = selected()
        selected.want(audio = null, subtitle = 5, secondary = 5)
        selected.onNewPlayer()
        selected.report(0)
        assertEquals(listOf("音轨 null", "字幕 null", "第二条 null", "音轨变了"), done)
        assertNull(stage.ready?.selectedSecondarySubtitle)
    }

    @Test
    fun `关掉字幕，或者换成了第二条那条时，第二条也关掉，都按剧记下`() = runTest {
        val selected = selected()
        selected.onNewPlayer()
        selected.report(0, 2)
        selected.selectSecondary(4)
        assertEquals(4, selected.secondary)
        done.clear()
        selected.selectSubtitle(4)
        assertEquals(listOf("字幕 eng", "第二条 null"), done)
        assertNull(selected.secondary)
        advanceUntilIdle()
        assertEquals("eng", memory.tracks.values.single().subtitle?.language)

        selected.selectSecondary(3)
        selected.selectSubtitle(null)
        assertNull(selected.secondary)
    }

    /** [SelectedTracks.toggleSubtitles] 看列表里有哪几条，要先报告过轨道。 */
    private fun TestScope.playing(subtitle: Int?, secondary: Int? = null) = selected().also {
        it.want(audio = 1, subtitle = subtitle, secondary = secondary)
        it.onNewPlayer()
        it.report(*listOfNotNull(0, subtitle?.minus(1)).toIntArray())
    }

    private val remembered get() = memory.tracks.values.single()

    @Test
    fun `一个键关掉两条字幕，再按都恢复，按剧记的也恢复`() = runTest {
        val selected = playing(subtitle = 3, secondary = 4)
        assertNull(selected.toggleSubtitles())
        selected.report(0)
        assertEquals(listOf(null, null), listOf(selected.subtitle, selected.secondary))
        advanceUntilIdle()
        assertEquals(listOf(true, "chi"), listOf(remembered.subtitlesOff, remembered.subtitle?.language))

        done.clear()
        assertEquals(3, selected.toggleSubtitles())
        assertEquals(listOf("字幕 chi", "第二条 eng"), done)
        advanceUntilIdle()
        assertEquals(false, remembered.subtitlesOff)
        assertEquals("eng", remembered.secondarySubtitle?.language)
    }

    @Test
    fun `在面板里关掉的，按键恢复的也是它`() = runTest {
        val selected = playing(subtitle = 3)
        selected.toggleSubtitles()
        selected.report(0)
        selected.toggleSubtitles()
        selected.report(0, 2)
        selected.selectSubtitle(4)
        selected.report(0, 3)
        selected.selectSubtitle(null)
        selected.report(0)
        assertEquals(4, selected.toggleSubtitles())
    }

    @Test
    fun `换了播放器、还没读出轨道时连按两下，还是原来那两条`() = runTest {
        val selected = playing(subtitle = 3, secondary = 4)
        selected.wantCurrent()
        selected.onNewPlayer()
        assertNull(selected.toggleSubtitles())
        assertEquals(3, selected.toggleSubtitles())
        done.clear()
        selected.report(0)
        assertEquals(listOf("音轨 jpn", "字幕 chi", "第二条 eng"), done.take(3))
    }

    /** 这一集用着从手机传来的字幕，这部剧记着英文。返回它的序号。 */
    private suspend fun useSubtitleFromPhone(): Int {
        val local = -101
        assertTrue(LocalSubtitles.isLocal(local))
        val item = stage.playing!!
        val added = subtitleTrack(local, "chi").copy(language = null, title = "手机传来的", isExternal = true)
        item.version = item.version.copy(subtitleTracks = item.version.subtitleTracks + added)
        val id = TrackMatcher.externalSubtitleId(local)
        tracks = tracks + PlayerTrack(5, PlayerTrack.Type.TEXT, id, null, supported = true, selected = false)
        memory.rememberSubtitle(testSession, "series", subtitleTrack(4, "eng").traits())
        return local
    }

    @Test
    fun `关掉再恢复从手机传来的字幕，这部剧的其他集还用原来记的`() = runTest {
        val local = useSubtitleFromPhone()
        val selected = playing(subtitle = null)
        selected.showSubtitle(local)
        selected.report(0, 5)
        assertEquals(local, selected.subtitle)
        selected.toggleSubtitles()
        selected.report(0)
        advanceUntilIdle()
        assertEquals(listOf(true, "eng"), listOf(remembered.subtitlesOff, remembered.subtitle?.language))
        assertEquals(local, selected.toggleSubtitles())
        advanceUntilIdle()
        assertEquals(listOf(false, "eng"), listOf(remembered.subtitlesOff, remembered.subtitle?.language))
    }

    @Test
    fun `关掉从手机传来的字幕后换到下一集，按键显示这部剧原来用的，不改记的`() = runTest {
        val local = useSubtitleFromPhone()
        val selected = playing(subtitle = null)
        selected.begin(stage.playing!!, memory.trackPreference(testSession, "series"))
        selected.showSubtitle(local)
        selected.report(0, 5)
        selected.toggleSubtitles()
        advanceUntilIdle()

        // 下一集没有传来的那条
        stage.playing = playing(episode("e2"), stage.playing!!.version.withLocalSubtitles(emptyList()))
        tracks = tracks.dropLast(1)
        selected.begin(stage.playing!!, memory.trackPreference(testSession, "series"))
        selected.want(audio = 1, subtitle = null, secondary = null)
        selected.onNewPlayer()
        selected.report(0)
        assertEquals(4, selected.toggleSubtitles())
        advanceUntilIdle()
        assertEquals(listOf(false, "eng"), listOf(remembered.subtitlesOff, remembered.subtitle?.language))
    }

    @Test
    fun `这部剧本来关着字幕，只有这一集用了传来的，关掉再恢复以后还是关着`() = runTest {
        val local = useSubtitleFromPhone()
        memory.rememberSubtitle(testSession, "series", null)
        val selected = playing(subtitle = null)
        selected.showSubtitle(local)
        selected.report(0, 5)
        selected.toggleSubtitles()
        selected.report(0)
        // 关着时在面板里又选了一次“关闭字幕”，不算
        selected.selectSubtitle(null)
        assertEquals(local, selected.toggleSubtitles())
        advanceUntilIdle()
        assertEquals(true, remembered.subtitlesOff)
    }

    @Test
    fun `这部剧关着字幕，按键显示了从手机传来的，其他集还是关着`() = runTest {
        useSubtitleFromPhone()
        memory.rememberSubtitle(testSession, "series", null)
        // 这个文件里只有传来的那一条
        val item = stage.playing!!
        item.version = item.version.copy(subtitleTracks = item.version.subtitleTracks.takeLast(1))
        tracks = tracks.filter { it.type == PlayerTrack.Type.AUDIO || it.groupIndex == 5 }
        val selected = playing(subtitle = null)
        selected.begin(item, memory.trackPreference(testSession, "series"))
        assertEquals(item.version.subtitleTracks.single().index, selected.toggleSubtitles())
        advanceUntilIdle()
        assertEquals(true, remembered.subtitlesOff)
    }

    @Test
    fun `不是用户选的不记下`() = runTest {
        val selected = selected()
        selected.onNewPlayer()
        selected.report(0)
        selected.showSubtitle(3)
        selected.closeSecondary()
        advanceUntilIdle()
        assertEquals(0, memory.tracks.size)
    }

    @Test
    fun `重试时接着用现在这几条；还没读出轨道就出错的，还是原来想要的`() = runTest {
        val selected = selected()
        selected.want(audio = 1, subtitle = 3, secondary = null)
        selected.onNewPlayer()
        selected.wantCurrent()
        assertEquals(3, selected.subtitle)

        selected.report(1, 3)
        selected.wantCurrent()
        selected.onNewPlayer()
        assertEquals(listOf(2, 4), listOf(selected.audio, selected.subtitle))
    }

    @Test
    fun `刚换了播放器、还没读出轨道时，选的音轨是新的那条`() = runTest {
        val selected = selected()
        selected.want(audio = 1, subtitle = null, secondary = null)
        selected.onNewPlayer()
        selected.report(0)
        assertEquals(1, selected.chosenAudio)
        selected.want(audio = 2, subtitle = null, secondary = null)
        selected.onNewPlayer()
        assertEquals(1, stage.ready?.selectedAudio)
        assertEquals(2, selected.chosenAudio)
        // 读出来一看放不了，还是选的那条
        tracks = tracks.map { it.copy(supported = it.type != PlayerTrack.Type.AUDIO) }
        selected.report()
        assertNull(selected.audio)
        assertEquals(2, selected.chosenAudio)
    }

    @Test
    fun `没有播放器时第二条字幕不算选上`() = runTest {
        val selected = selected()
        selected.onNewPlayer()
        selected.report(0)
        engine.ready = false
        selected.selectSecondary(4)
        assertNull(stage.ready?.selectedSecondarySubtitle)
    }
}
