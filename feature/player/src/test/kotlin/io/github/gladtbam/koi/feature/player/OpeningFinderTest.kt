package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.data.PlaybackSettings
import io.github.gladtbam.koi.core.model.Chapter
import io.github.gladtbam.koi.core.model.EpisodePrint
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaSegment
import io.github.gladtbam.koi.core.model.RepeatedSound
import io.github.gladtbam.koi.core.model.SegmentType
import io.github.gladtbam.koi.core.model.SeriesSounds
import io.github.gladtbam.koi.core.model.SkipMode
import io.github.gladtbam.koi.core.model.SkipPreferences
import io.github.gladtbam.koi.core.model.SoundPrint
import io.github.gladtbam.koi.core.testing.FakeSeriesSoundsRepository
import io.github.gladtbam.koi.player.engine.EpisodeSound
import io.github.gladtbam.koi.player.engine.SoundComparison
import java.util.Random
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** 指纹用随机数代替：互不相干的两个平均差约 16 位，和真的一样。 */
@OptIn(ExperimentalCoroutinesApi::class)
class OpeningFinderTest {
    private val stage = stage()
    private val sounds = FakeSeriesSoundsRepository()
    private val skipped = mutableListOf<MediaSegment>()

    private val song = noise(1, seconds = 40)
    private val known = RepeatedSound(SoundComparison.sparse(song))

    private fun noise(seed: Long, seconds: Int): IntArray {
        val random = Random(seed)
        var print = 0
        return IntArray(seconds * SoundPrint.FRAMES_PER_SECOND) { frame ->
            // 相邻两帧的窗口大半重叠，指纹很像：单数帧只比前一帧差几位
            print = if (frame % 2 == 0) random.nextInt() or 1 else print xor (random.nextInt() and 0x11110)
            print
        }
    }

    /** 十分钟的一段，[song] 从第 [at] 秒开始。 */
    private fun half(seed: Long, at: Int) =
        noise(seed, seconds = 600).also { song.copyInto(it, at * SoundPrint.FRAMES_PER_SECOND) }

    private fun item(id: String, minutes: Int = 24): MediaItem = episode(id).copy(runTimeMillis = minutes * 60_000L)

    private fun TestScope.finder() = OpeningFinder(stage, backgroundScope, sounds) { skipped += it }

    private fun listening(finder: OpeningFinder, settings: PlaybackSettings = PlaybackSettings()): PlayingItem {
        val playing = playing(item("e3"))
        stage.playing = playing
        finder.listen(playing, itemDetail(playing.item), settings)
        return playing
    }

    private suspend fun remember(vararg repeated: RepeatedSound) {
        val playing = playing(item("e3"))
        sounds.update(playing.session, playing.group) { SeriesSounds(repeated.toList()) }
    }

    /** 播放器从第 [at] 秒开始听到了片头曲的 [seconds] 秒，从曲子的第 [from] 秒起。 */
    private fun PlayingItem.hearSong(at: Int, seconds: Int = 5, from: Int = 0) {
        val rate = SoundPrint.FRAMES_PER_SECOND
        repeat(seconds * rate) { heard!!.sound.hear((at + from) * rate + it, song[from * rate + it]) }
    }

    @Test
    fun `听到记过的片头就提示，记住是哪一段`() = runTest {
        remember(known)
        val playing = listening(finder())
        runCurrent()
        playing.hearSong(at = 90)
        runCurrent()
        val segment = stage.ready!!.skipSegments.single()
        assertEquals(SegmentType.INTRO, segment.type)
        assertEquals(90_000.0, segment.startMillis.toDouble(), 200.0)
        assertEquals(130_000.0, segment.endMillis.toDouble(), 500.0)
        assertSame(known, playing.heard!!.segments[segment])
    }

    @Test
    fun `后半段听到的是片尾，不超过片长`() = runTest {
        remember(known)
        val playing = listening(finder())
        runCurrent()
        playing.hearSong(at = 24 * 60 - 40)
        runCurrent()
        val segment = stage.ready!!.skipSegments.single()
        assertEquals(SegmentType.OUTRO, segment.type)
        assertEquals(24 * 60_000L, segment.endMillis)
    }

    @Test
    fun `自动跳过只跳从头播过来的，确认过没有由跳过的地方看`() = runTest {
        val automatic = SkipPreferences(intro = SkipMode.AUTO)
        stage.update { it.copy(skipPreferences = automatic) }
        val settings = PlaybackSettings(skipPreferences = automatic)

        remember(known)
        val finder = finder()
        listening(finder, settings).also { runCurrent() }.hearSong(at = 90, from = 20)
        runCurrent()
        assertTrue("从中间看起的不跳", skipped.isEmpty())

        stage.update { it.copy(skipSegments = emptyList()) }
        listening(finder, settings).also { runCurrent() }.hearSong(at = 90)
        runCurrent()
        assertEquals(SegmentType.INTRO, skipped.single().type)
    }

    @Test
    fun `和已经有的片段重叠时不再加`() = runTest {
        val song = noise(1, seconds = 40)
        remember(known, RepeatedSound(SoundComparison.sparse(song).copyOf(280)))
        val playing = listening(finder())
        runCurrent()
        playing.hearSong(at = 90)
        runCurrent()
        assertEquals(1, stage.ready!!.skipSegments.size)
    }

    @Test
    fun `服务器标了片头的，听到的片头不再加，片尾照加`() = runTest {
        remember(known)
        val intro = MediaSegment(SegmentType.INTRO, 0, 60_000)
        val playing = listening(finder())
        stage.update { it.copy(skipSegments = listOf(intro)) }
        runCurrent()
        playing.hearSong(at = 90)
        runCurrent()
        assertEquals(listOf(intro), stage.ready!!.skipSegments)
        assertEquals("听到过，播完后不再当成新的学", 1, playing.heard!!.result("e3").knownOpenings.size)
        playing.hearSong(at = 24 * 60 - 60)
        runCurrent()
        assertEquals(listOf(SegmentType.INTRO, SegmentType.OUTRO), stage.ready!!.skipSegments.map { it.type })
    }

    @Test
    fun `已经换到下一集时不加到新的一集上`() = runTest {
        remember(known)
        val playing = listening(finder())
        runCurrent()
        stage.playing = playing(item("e4"))
        playing.hearSong(at = 90)
        runCurrent()
        assertTrue(stage.ready!!.skipSegments.isEmpty())
    }

    @Test
    fun `已经有数据、不是单集、太短、关掉设置时不听`() = runTest {
        val finder = finder()
        fun listens(
            settings: PlaybackSettings = PlaybackSettings(),
            item: MediaItem = item("e3"),
            chapters: List<Chapter> = emptyList(),
            segments: List<MediaSegment>? = null,
        ): Boolean {
            val playing = playing(item)
            finder.listen(playing, itemDetail(item).copy(chapters = chapters, segments = segments), settings)
            return playing.heard != null
        }
        assertTrue(listens())
        assertTrue("服务器查过、没有", listens(segments = emptyList()))
        val intro = MediaSegment(SegmentType.INTRO, 0, 90_000)
        val outro = MediaSegment(SegmentType.OUTRO, 1_300_000, 1_390_000)
        assertFalse(listens(segments = listOf(intro, outro)))
        assertFalse(listens(chapters = listOf(Chapter(0, "OP"), Chapter(90_000, "A"), Chapter(1_300_000, "ED"))))
        assertTrue("只有片头的数据，片尾还要听", listens(segments = listOf(intro)))
        assertTrue("只标了预告", listens(segments = listOf(MediaSegment(SegmentType.PREVIEW, 1_400_000, 1_440_000))))
        val noOutro = SkipPreferences(outro = SkipMode.NEVER)
        assertFalse("片尾不提示，不用听", listens(PlaybackSettings(skipPreferences = noOutro), segments = listOf(intro)))
        assertFalse(listens(item = movie("m1").copy(runTimeMillis = 7_200_000)))
        assertFalse(listens(item = item("e3", minutes = 4)))
        assertFalse(listens(item = episode("e3")))
        assertFalse(listens(settings = PlaybackSettings(recognizeOpenings = false)))
        val never = SkipPreferences(intro = SkipMode.NEVER, outro = SkipMode.NEVER)
        assertFalse(listens(settings = PlaybackSettings(skipPreferences = never)))
    }

    private fun heard(id: String, opening: IntArray, ending: IntArray = IntArray(0)) =
        HeardEpisode.Result(id, opening, ending)

    @Test
    fun `看完第二集就认出片头，第一集只留着比`() {
        val first = SeriesSoundLearning.learn(SeriesSounds(), heard("e1", half(2, at = 30), half(3, at = 500)))
        assertTrue(first.repeated.isEmpty())
        assertEquals("e1", first.opening?.itemId)
        assertEquals("e1", first.ending?.itemId)

        val second = SeriesSoundLearning.learn(first, heard("e2", half(4, at = 95), noise(5, seconds = 480)))
        val found = second.repeated.single()
        assertEquals(40_000.0, found.lengthMillis.toDouble(), 1_000.0)
        assertFalse(found.confirmed)
        assertEquals("e2", second.opening?.itemId)
    }

    @Test
    fun `同一集再看一遍不和自己比，分几次看的拼起来`() {
        val whole = half(2, at = 30)
        val middle = 300 * SoundPrint.FRAMES_PER_SECOND
        val firstPart = whole.copyOf(middle).copyOf(whole.size)
        val secondPart = IntArray(whole.size).also { whole.copyInto(it, middle, middle) }
        val first = SeriesSoundLearning.learn(SeriesSounds(), heard("e1", firstPart))
        val again = SeriesSoundLearning.learn(first, heard("e1", secondPart))
        assertTrue(again.repeated.isEmpty())
        assertArrayEquals(SoundComparison.sparse(whole), again.opening!!.frames)
    }

    @Test
    fun `只看了一小会儿的不盖掉上一集完整的`() {
        val saved = SeriesSounds(opening = EpisodePrint("e1", SoundComparison.sparse(half(2, at = 30))))
        val glance = noise(4, seconds = 20).copyOf(600 * SoundPrint.FRAMES_PER_SECOND)
        assertSame(saved.opening, SeriesSoundLearning.learn(saved, heard("e2", glance)).opening)

        // 看了几分钟就停下，过一会儿接着看完：还能和上一集比
        val whole = half(4, at = 300)
        val stopped = whole.copyOf(150 * SoundPrint.FRAMES_PER_SECOND).copyOf(whole.size)
        val afterFirstPart = SeriesSoundLearning.learn(saved, heard("e2", stopped))
        assertSame(saved.opening, afterFirstPart.opening)
        val rest = whole.copyOf().also { it.fill(SoundPrint.UNKNOWN, 0, stopped.count { print -> print != 0 }) }
        assertEquals(1, SeriesSoundLearning.learn(afterFirstPart, heard("e2", rest)).repeated.size)
        // 第一集只看了几分钟，没有别的可留，先留着
        assertEquals("e1", SeriesSoundLearning.learn(SeriesSounds(), heard("e1", stopped)).opening?.itemId)
    }

    @Test
    fun `没确认过的可能认错了：找到更长的就换成它，确认过的不再比`() {
        val music = RepeatedSound(SoundComparison.sparse(noise(8, seconds = 22)))
        val before = EpisodePrint("e2", SoundComparison.sparse(half(4, at = 95)))
        fun learned(known: RepeatedSound) = SeriesSoundLearning.learn(
            SeriesSounds(listOf(known), opening = before),
            HeardEpisode.Result("e3", half(6, at = 200), IntArray(0), knownOpenings = listOf(known)),
        )
        val corrected = learned(music)
        assertEquals("配乐换成了片头曲", 40_000.0, corrected.repeated.single().lengthMillis.toDouble(), 1_000.0)
        assertEquals("e3", corrected.opening?.itemId)
        val settled = learned(music.confirm())
        assertArrayEquals(music.frames, settled.repeated.single().frames)
        assertSame(before, settled.opening)
        // 已经记着的更长时不换
        val longer = RepeatedSound(SoundComparison.sparse(noise(8, seconds = 60)))
        assertArrayEquals(longer.frames, learned(longer).repeated.single().frames)
    }

    @Test
    fun `认出来的那一段从指纹里去掉，不会再认成新的`() = runTest {
        remember(known)
        val playing = listening(finder())
        runCurrent()
        val whole = half(4, at = 90)
        whole.forEachIndexed { frame, print -> playing.heard!!.sound.hear(frame, print) }
        runCurrent()
        val result = playing.heard!!.result("e3")
        assertEquals(1, result.knownOpenings.size)
        val rate = SoundPrint.FRAMES_PER_SECOND
        assertTrue(result.opening.slice(91 * rate until 129 * rate).all { it == SoundPrint.UNKNOWN })
        assertTrue(result.opening.slice(0 until 89 * rate).none { it == SoundPrint.UNKNOWN })
        assertTrue("原来的不改", playing.heard!!.sound.opening[100 * rate] != SoundPrint.UNKNOWN)
    }

    @Test
    fun `撤销过的不再算确认过；几乎没听就退出的不比也不存`() = runTest {
        remember(known.confirm())
        val learning = SeriesSoundLearning(sounds, this, StandardTestDispatcher(testScheduler))
        val playing = listening(finder())
        learning.doubt(playing, RepeatedSound(known.frames.copyOf(), confirmed = true))
        advanceUntilIdle()
        assertFalse(sounds.saved.values.single().repeated.single().confirmed)

        val other = playing(item("x1").copy(seriesId = "other"))
        other.heard = HeardEpisode(EpisodeSound(24 * 60_000L) {})
        repeat(15 * SoundPrint.FRAMES_PER_SECOND) { other.heard!!.sound.hear(it, it + 1) }
        learning.keep(other)
        advanceUntilIdle()
        assertEquals(1, sounds.saved.size)
    }

    @Test
    fun `按提示跳过了的记成确认过，最近听到的排在前面`() {
        val other = RepeatedSound(noise(9, seconds = 20))
        // 存下来再读回来的不是同一个对象
        val sameSong = RepeatedSound(known.frames.copyOf())
        val result = HeardEpisode.Result(
            itemId = "e4",
            opening = half(6, at = 10),
            ending = IntArray(0),
            knownOpenings = listOf(sameSong),
            skipped = setOf(sameSong),
        )
        val saved = SeriesSounds(listOf(other, known), opening = EpisodePrint("e3", noise(7, seconds = 100)))
        val learned = SeriesSoundLearning.learn(saved, result)
        assertEquals(2, learned.repeated.size)
        assertArrayEquals(known.frames, learned.repeated.first().frames)
        assertTrue(learned.repeated.first().confirmed)
        assertFalse(learned.repeated.last().confirmed)
        assertSame("认出来了就不用换", saved.opening, learned.opening)
    }

    @Test
    fun `记满时去掉很久没听到的`() {
        val old = List(SeriesSoundLearning.MAX_SOUNDS) { RepeatedSound(noise(20L + it, seconds = 10)) }
        val saved = SeriesSounds(old, opening = EpisodePrint("e1", SoundComparison.sparse(half(2, at = 30))))
        val learned = SeriesSoundLearning.learn(saved, heard("e2", half(4, at = 95)))
        assertEquals(SeriesSoundLearning.MAX_SOUNDS, learned.repeated.size)
        assertFalse(learned.repeated.any { it.frames.contentEquals(old.last().frames) })
    }

    @Test
    fun `放掉播放器后在后台比完，按剧存下`() = runTest {
        val learning = SeriesSoundLearning(sounds, this, StandardTestDispatcher(testScheduler))
        for ((id, at) in listOf("e1" to 30, "e2" to 95)) {
            val playing = playing(item(id))
            OpeningFinder(stage, backgroundScope, sounds) {}.listen(
                playing,
                itemDetail(playing.item),
                PlaybackSettings(),
            )
            half(at.toLong(), at).forEachIndexed { frame, print -> playing.heard!!.sound.hear(frame, print) }
            learning.keep(playing)
            advanceUntilIdle()
        }
        val saved = sounds.saved.values.single()
        assertNotNull(saved.opening)
        assertEquals(1, saved.repeated.size)
        assertNull(playing(item("e3")).heard)
    }

    @Test
    fun `按提示跳过时记下来，别的片段不算`() {
        val playing = playing(item("e3"))
        val episode = HeardEpisode(EpisodeSound(24 * 60_000L) {})
        val segment = MediaSegment(SegmentType.INTRO, 90_000, 130_000)
        episode.segments[segment] = known
        playing.heard = episode
        episode.onSkipped(MediaSegment(SegmentType.INTRO, 0, 90_000))
        assertTrue(episode.result("e3").skipped.isEmpty())
        episode.onSkipped(segment)
        assertEquals(setOf(known), episode.result("e3").skipped)
        assertFalse("还没确认过", episode.mayAutoSkip(segment))
        assertTrue("不是听出来的", episode.mayAutoSkip(MediaSegment(SegmentType.INTRO, 0, 90_000)))
        episode.segments[segment] = known.confirm()
        assertTrue(episode.mayAutoSkip(segment))
    }
}
